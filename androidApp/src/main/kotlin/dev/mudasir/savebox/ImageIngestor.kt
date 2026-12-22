package dev.mudasir.savebox

import android.content.Context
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

data class IngestedImage(val path: String, val ocrText: String?, val source: SourceApp)

/**
 * Copies a shared or picked image into private app storage (so it survives the original being
 * deleted) and reads any text in it with ML Kit, entirely on the device.
 */
class ImageIngestor(private val context: Context) {

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val imagesDir: File by lazy { File(context.filesDir, "images").apply { mkdirs() } }

    suspend fun ingest(uri: Uri): IngestedImage? = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val extension = name?.substringAfterLast('.', "")?.lowercase()?.takeIf { it in setOf("png", "webp", "gif", "jpeg") } ?: "jpg"
        val file = File(imagesDir, "${UUID.randomUUID()}.$extension")
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            } != null
        }.getOrDefault(false)
        if (!copied) {
            file.delete()
            return@withContext null
        }
        val text = runCatching {
            recognizer.process(InputImage.fromFilePath(context, Uri.fromFile(file))).await().text
        }.onFailure { Log.w("SaveBox", "OCR failed", it) }.getOrNull()

        val isScreenshot = name?.contains("screenshot", ignoreCase = true) == true ||
            uri.toString().contains("screenshot", ignoreCase = true)
        IngestedImage(file.absolutePath, text?.trim()?.takeIf { it.isNotEmpty() }, if (isScreenshot) SourceApp.SCREENSHOT else SourceApp.GALLERY)
    }

    /** Copies, reads and saves each image. Returns the results that worked. */
    suspend fun ingestAndSave(uris: List<Uri>, capture: CaptureService, sharedText: String? = null): List<CaptureResult> =
        uris.mapNotNull { uri ->
            val image = ingest(uri) ?: return@mapNotNull null
            capture.captureImage(image.path, image.ocrText, image.source, sharedText)
        }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}
