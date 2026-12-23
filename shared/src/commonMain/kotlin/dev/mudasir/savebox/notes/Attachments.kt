package dev.mudasir.savebox.notes

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.db.SqlDriver
import dev.mudasir.savebox.db.SaveBoxDatabase
import dev.mudasir.savebox.util.nowMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

enum class MediaKind { IMAGE, VIDEO }

/** A photo or video stored encrypted on a protected note. */
data class Attachment(
    val id: String,
    val noteId: Long,
    val kind: MediaKind,
    val sizeBytes: Long,
    val durationMs: Long?,
    val createdAt: Long,
)

/** Metadata only; the media bytes are ciphertext files managed by [MediaVault]. */
class AttachmentRepository(
    driver: SqlDriver,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = ::nowMillis,
) {
    private val q = SaveBoxDatabase(driver).attachmentQueries

    fun observe(noteId: Long): Flow<List<Attachment>> =
        q.selectAttachmentsForNote(noteId, ::toModel).asFlow().mapToList(dispatcher)

    /** noteId → number of attachments, for the notes list. */
    fun observeCounts(): Flow<Map<Long, Long>> =
        q.countAttachmentsByNote().asFlow().mapToList(dispatcher).map { rows -> rows.associate { it.noteId to it.total } }

    suspend fun get(id: String): Attachment? = withContext(dispatcher) { q.selectAttachment(id, ::toModel).executeAsOneOrNull() }

    suspend fun forNote(noteId: Long): List<Attachment> =
        withContext(dispatcher) { q.selectAttachmentsForNote(noteId, ::toModel).executeAsList() }

    suspend fun allIds(): Set<String> = withContext(dispatcher) { q.selectAllAttachmentIds().executeAsList().toSet() }

    suspend fun insert(id: String, noteId: Long, kind: MediaKind, sizeBytes: Long, durationMs: Long?) =
        withContext(dispatcher) { q.insertAttachment(id, noteId, kind.name, sizeBytes, durationMs, clock()) }

    suspend fun delete(id: String) = withContext(dispatcher) { q.deleteAttachment(id) }

    suspend fun deleteForNote(noteId: Long) = withContext(dispatcher) { q.deleteAttachmentsForNote(noteId) }

    private fun toModel(id: String, noteId: Long, kind: String, sizeBytes: Long, durationMs: Long?, createdAt: Long) =
        Attachment(id, noteId, runCatching { MediaKind.valueOf(kind) }.getOrDefault(MediaKind.IMAGE), sizeBytes, durationMs, createdAt)
}

/**
 * Lets other encrypted stores (media) open their keys while the user has just authenticated, and
 * forget them when the vault locks. [NotesService] calls these.
 */
interface VaultKeyHook {
    /** Called right after a successful unlock, inside the Keystore's short auth window. */
    suspend fun onUnlock(cipher: NoteCipher)

    fun onLock()

    /** A protected note was deleted; remove anything stored for it. */
    suspend fun onNoteDeleted(noteId: Long)

    /** True when [noteId] still has something stored that only makes sense encrypted. */
    suspend fun hasContent(noteId: Long): Boolean
}

sealed interface ImportResult {
    data class Imported(val count: Int, val failed: Int) : ImportResult
    data object Locked : ImportResult
}

/** Encrypted photos and videos attached to protected notes. Everything needs the vault unlocked. */
interface MediaVault {
    /** True while the media key is in memory (vault unlocked). */
    val isOpen: StateFlow<Boolean>

    fun observe(noteId: Long): Flow<List<Attachment>>

    fun observeCounts(): Flow<Map<Long, Long>>

    /** Decrypted JPEG thumbnail, or null when locked / missing. */
    suspend fun thumbnail(attachment: Attachment): ByteArray?

    /** Decrypted original photo bytes, or null when locked / missing. */
    suspend fun image(attachment: Attachment): ByteArray?

    /**
     * Decrypts a video into a private temporary file for playback; the file is deleted by
     * [releasePlayback] and whenever the vault locks. Null when locked / missing.
     */
    suspend fun preparePlayback(attachment: Attachment): String?

    fun releasePlayback()

    suspend fun delete(attachment: Attachment)
}
