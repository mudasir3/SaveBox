package dev.mudasir.savebox

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dev.mudasir.savebox.capture.CaptureResult
import dev.mudasir.savebox.capture.CaptureService
import dev.mudasir.savebox.model.SourceApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class IngestedImage(
    val path: String,
    val ocrText: String?,
    val source: SourceApp,
    val isVideoFrame: Boolean,
)

/**
 * Copies a shared or picked image into private app storage (so it survives the original being
 * deleted) and reads any text in it with ML Kit, entirely on the device. For a video, a frame
 * is taken as its preview instead of copying the whole file.
 */
class ImageIngestor(private val context: Context) {

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val imagesDir: File by lazy { File(context.filesDir, "images").apply { mkdirs() } }

    suspend fun ingest(uri: Uri): IngestedImage? = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val mime = context.contentResolver.getType(uri).orEmpty()
        val isVideo = mime.startsWith("video/") ||
            (mime.isEmpty() && name?.substringAfterLast('.')?.lowercase() in setOf("mp4", "mov", "webm", "mkv", "3gp"))

        val file = if (isVideo) videoFrame(uri) else copyImage(uri, name)
        file ?: return@withContext null

        val text = runCatching {
            recognizer.process(InputImage.fromFilePath(context, Uri.fromFile(file))).await().text
        }.onFailure { Log.w("SaveBox", "OCR failed", it) }.getOrNull()

        val isScreenshot = name?.contains("screenshot", ignoreCase = true) == true ||
            uri.toString().contains("screenshot", ignoreCase = true)
        IngestedImage(
            path = file.absolutePath,
            ocrText = text?.trim()?.takeIf { it.isNotEmpty() },
            source = if (isScreenshot) SourceApp.SCREENSHOT else SourceApp.GALLERY,
            isVideoFrame = isVideo,
        )
    }

    /** A picked photo used only as a save's cover: copied, not read. */
    suspend fun ingestCover(uri: Uri): String? = withContext(Dispatchers.IO) {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val file = if (mime.startsWith("video/")) videoFrame(uri) else copyImage(uri, displayName(uri))
        file?.absolutePath
    }

    /** Copies, reads and saves each image or video frame. Returns the results that worked. */
    suspend fun ingestAndSave(uris: List<Uri>, capture: CaptureService, sharedText: String? = null): List<CaptureResult> =
        uris.mapNotNull { uri ->
            val image = ingest(uri) ?: return@mapNotNull null
            capture.captureImage(image.path, image.ocrText, image.source, sharedText, image.isVideoFrame)
        }

    private fun copyImage(uri: Uri, name: String?): File? {
        val extension = name?.substringAfterLast('.', "")?.lowercase()
            ?.takeIf { it in setOf("png", "webp", "gif", "jpeg") } ?: "jpg"
        val file = File(imagesDir, "${UUID.randomUUID()}.$extension")
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            } != null
        }.getOrDefault(false)
        if (!copied) file.delete()
        return file.takeIf { copied }
    }

    /** Grabs a frame about one second in (past most black intro frames) and stores it as a JPEG. */
    private fun videoFrame(uri: Uri): File? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val frame = retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
                ?: return null
            val file = File(imagesDir, "${UUID.randomUUID()}.jpg")
            file.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            frame.recycle()
            file
        } catch (e: Exception) {
            Log.w("SaveBox", "Couldn't read a frame from the video", e)
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}
