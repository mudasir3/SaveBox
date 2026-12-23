package dev.mudasir.savebox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import dev.mudasir.savebox.notes.Attachment
import dev.mudasir.savebox.notes.AttachmentRepository
import dev.mudasir.savebox.notes.ImportResult
import dev.mudasir.savebox.notes.MediaKind
import dev.mudasir.savebox.notes.MediaVault
import dev.mudasir.savebox.notes.NoteCipher
import dev.mudasir.savebox.notes.VaultKeyHook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException
import java.util.UUID

/**
 * Encrypted photos/videos for protected notes.
 *
 * Envelope encryption: each file is encrypted in the app with Tink's streaming AEAD
 * (AES256-GCM-HKDF, 1 MB segments, so a 500 MB video never has to fit in memory). That data
 * keyset is itself encrypted with the Keystore key from [KeystoreNoteCipher] and stored as
 * `files/vault/media.keyset`; it is opened only during an unlock and dropped when the vault locks.
 * Each ciphertext is bound to its attachment id (associated data), so files can't be swapped.
 */
class TinkMediaVault(
    private val context: Context,
    private val repository: AttachmentRepository,
) : MediaVault, VaultKeyHook {

    private val dir = File(context.filesDir, "vault").apply { mkdirs() }
    private val playbackDir = File(context.cacheDir, "vault-play")
    private val keysetFile = File(dir, "media.keyset")

    @Volatile
    private var aead: StreamingAead? = null
    private val _isOpen = MutableStateFlow(false)
    override val isOpen: StateFlow<Boolean> = _isOpen.asStateFlow()

    init {
        StreamingAeadConfig.register()
        // A crash or kill during playback can leave a decrypted temp file; never keep it.
        playbackDir.deleteRecursively()
    }

    // ---------- VaultKeyHook ----------

    override suspend fun onUnlock(cipher: NoteCipher) = withContext(Dispatchers.IO) {
        val handle = if (keysetFile.exists()) {
            val clear = cipher.decrypt(keysetFile.readBytes()) // VaultException propagates to NotesService
            TinkProtoKeysetFormat.parseKeyset(clear, InsecureSecretKeyAccess.get())
        } else {
            val fresh = KeysetHandle.generateNew(KeyTemplates.get("AES256_GCM_HKDF_1MB"))
            val wrapped = cipher.encrypt(TinkProtoKeysetFormat.serializeKeyset(fresh, InsecureSecretKeyAccess.get()))
            val tmp = File(dir, "media.keyset.tmp")
            tmp.writeBytes(wrapped)
            if (!tmp.renameTo(keysetFile)) throw IOException("couldn't store media key")
            fresh
        }
        aead = handle.getPrimitive(StreamingAead::class.java)
        _isOpen.value = true
        cleanOrphans()
    }

    override fun onLock() {
        aead = null
        _isOpen.value = false
        releasePlayback()
    }

    override suspend fun onNoteDeleted(noteId: Long) {
        repository.forNote(noteId).forEach { deleteFiles(it.id) }
        repository.deleteForNote(noteId)
    }

    override suspend fun hasContent(noteId: Long): Boolean = repository.forNote(noteId).isNotEmpty()

    // ---------- MediaVault ----------

    override fun observe(noteId: Long): Flow<List<Attachment>> = repository.observe(noteId)

    override fun observeCounts(): Flow<Map<Long, Long>> = repository.observeCounts()

    override suspend fun thumbnail(attachment: Attachment): ByteArray? = readDecrypted(thumbFile(attachment.id), thumbAd(attachment.id))

    override suspend fun image(attachment: Attachment): ByteArray? = readDecrypted(dataFile(attachment.id), dataAd(attachment.id))

    override suspend fun preparePlayback(attachment: Attachment): String? = withContext(Dispatchers.IO) {
        val streaming = aead ?: return@withContext null
        playbackDir.mkdirs()
        val out = File(playbackDir, "${attachment.id}.mp4")
        try {
            dataFile(attachment.id).inputStream().use { raw ->
                streaming.newDecryptingStream(raw, dataAd(attachment.id)).use { clear -> out.outputStream().use { clear.copyTo(it) } }
            }
            out.absolutePath
        } catch (e: IOException) {
            Log.w(TAG, "video decrypt failed", e)
            out.delete()
            null
        }
    }

    override fun releasePlayback() {
        playbackDir.deleteRecursively()
    }

    override suspend fun delete(attachment: Attachment) {
        deleteFiles(attachment.id)
        repository.delete(attachment.id)
    }

    /**
     * Encrypts picked photos/videos into [noteId]. The originals are only read, never changed;
     * remove them from your gallery yourself if they shouldn't stay there.
     */
    suspend fun import(noteId: Long, uris: List<Uri>): ImportResult = withContext(Dispatchers.IO) {
        if (aead == null) return@withContext ImportResult.Locked
        var ok = 0
        uris.forEach { uri -> if (importOne(noteId, uri)) ok++ }
        ImportResult.Imported(ok, uris.size - ok)
    }

    private suspend fun importOne(noteId: Long, uri: Uri): Boolean {
        val streaming = aead ?: return false
        val id = UUID.randomUUID().toString()
        val mime = context.contentResolver.getType(uri).orEmpty()
        val kind = if (mime.startsWith("video/")) MediaKind.VIDEO else MediaKind.IMAGE
        return try {
            var size = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                dataFile(id).outputStream().use { raw ->
                    streaming.newEncryptingStream(raw, dataAd(id)).use { enc -> size = input.copyTo(enc) }
                }
            } ?: return false
            val (thumb, duration) = when (kind) {
                MediaKind.IMAGE -> imageThumb(uri) to null
                MediaKind.VIDEO -> videoThumbAndDuration(uri)
            }
            thumb?.let { bytes ->
                thumbFile(id).outputStream().use { raw ->
                    streaming.newEncryptingStream(raw, thumbAd(id)).use { it.write(bytes) }
                }
            }
            repository.insert(id, noteId, kind, size, duration)
            true
        } catch (e: IOException) {
            Log.w(TAG, "import failed", e)
            deleteFiles(id)
            false
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "import failed", e)
            deleteFiles(id)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "no permission to read picked item", e)
            deleteFiles(id)
            false
        }
    }

    private suspend fun readDecrypted(file: File, ad: ByteArray): ByteArray? = withContext(Dispatchers.IO) {
        val streaming = aead ?: return@withContext null
        if (!file.exists()) return@withContext null
        try {
            file.inputStream().use { raw -> streaming.newDecryptingStream(raw, ad).use(InputStream::readBytes) }
        } catch (e: IOException) {
            Log.w(TAG, "decrypt failed for ${file.name}", e)
            null
        }
    }

    /** Files with no database row (e.g. the app died mid-import) are removed. */
    private suspend fun cleanOrphans() {
        val known = repository.allIds()
        dir.listFiles()?.forEach { f ->
            val id = f.name.substringBefore('.')
            if (f.name.endsWith(".bin") && id !in known) f.delete()
        }
    }

    private fun deleteFiles(id: String) {
        dataFile(id).delete()
        thumbFile(id).delete()
    }

    private fun dataFile(id: String) = File(dir, "$id.data.bin")
    private fun thumbFile(id: String) = File(dir, "$id.thumb.bin")
    private fun dataAd(id: String) = "savebox:media:$id".encodeToByteArray()
    private fun thumbAd(id: String) = "savebox:thumb:$id".encodeToByteArray()

    // ---------- Thumbnails (made from the original, never written to disk in clear) ----------

    private fun imageThumb(uri: Uri): ByteArray? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= THUMB_PX && bounds.outHeight / (sample * 2) >= THUMB_PX) sample *= 2
        val bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
        bitmap?.let { rotateForExif(uri, it) }?.let(::squareJpeg)
    } catch (e: IOException) {
        Log.w(TAG, "thumbnail failed", e)
        null
    }

    private fun rotateForExif(uri: Uri, bitmap: Bitmap): Bitmap {
        val degrees = runCatching {
            context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        }.getOrDefault(0)
        if (degrees == 0) return bitmap
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }

    private fun videoThumbAndDuration(uri: Uri): Pair<ByteArray?, Long?> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val frame = retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: retriever.frameAtTime
            frame?.let(::squareJpeg) to duration
        } catch (e: RuntimeException) {
            Log.w(TAG, "video frame failed", e)
            null to null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Centre-crop to a square of [THUMB_PX] and JPEG-encode in memory. */
    private fun squareJpeg(src: Bitmap): ByteArray {
        val side = minOf(src.width, src.height)
        val cropped = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(cropped, THUMB_PX, THUMB_PX, true)
        return ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
            out.toByteArray()
        }
    }

    private companion object {
        const val TAG = "SaveBoxVault"
        const val THUMB_PX = 320
    }
}

