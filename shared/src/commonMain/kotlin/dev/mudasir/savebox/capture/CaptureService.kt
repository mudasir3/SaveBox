package dev.mudasir.savebox.capture

import dev.mudasir.savebox.data.SaveRepository
import dev.mudasir.savebox.model.Save
import dev.mudasir.savebox.model.SaveDraft
import dev.mudasir.savebox.model.SaveStatus
import dev.mudasir.savebox.model.SourceApp
import dev.mudasir.savebox.tagging.Tagger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class CaptureResult(val saveId: Long, val duplicate: Boolean)

/**
 * Downloads a preview image into app storage and returns the local file path.
 * Needed because CDN thumbnail links (TikTok's especially) stop working after a few days.
 */
fun interface ThumbnailStore {
    suspend fun download(imageUrl: String): String?
}

/**
 * Turns whatever was shared into a save in under a second (tags come from the text we already have),
 * then enriches it in the background with the link preview.
 */
class CaptureService(
    private val repo: SaveRepository,
    private val tagger: Tagger,
    private val fetcher: LinkMetadataFetcher?,
    private val backgroundScope: CoroutineScope,
    private val thumbnails: ThumbnailStore? = null,
) {

    /** Text shared from another app's share sheet, or pasted into quick capture. */
    suspend fun captureText(text: String?, subject: String? = null): CaptureResult? {
        val combined = listOfNotNull(subject?.takeIf { it.isNotBlank() }, text?.takeIf { it.isNotBlank() })
            .joinToString("\n")
            .trim()
        if (combined.isEmpty()) return null

        val url = extractFirstUrl(combined)
        if (url != null) {
            repo.findByUrl(url)?.let { existing ->
                if (!existing.status.isOpen) repo.setStatus(existing.id, SaveStatus.ACTIVE) else repo.markOpened(existing.id)
                if (existing.previewImage == null) enrich(existing.id, url, existing.sourceApp, existing.body)
                return CaptureResult(existing.id, duplicate = true)
            }
        }

        val source = detectSource(url)
        val body = stripUrl(combined, url)
        val tags = tagger.classify(body.orEmpty(), url, source)
        val id = repo.add(
            SaveDraft(
                sourceApp = source,
                url = url,
                body = body,
                // YouTube thumbnails are known from the video ID, so they show up instantly.
                thumbnailUrl = youtubeThumbnailUrl(url),
                type = tags.type,
                intent = tags.intent,
                tags = tags.tags,
            ),
        )
        if (url != null) enrich(id, url, source, body)
        return CaptureResult(id, duplicate = false)
    }

    /**
     * An image already copied into app storage (or a frame taken from a shared video),
     * with any text the on-device OCR found in it.
     */
    suspend fun captureImage(
        localPath: String,
        ocrText: String?,
        source: SourceApp,
        sharedText: String? = null,
        isVideoFrame: Boolean = false,
    ): CaptureResult {
        val text = listOfNotNull(sharedText, ocrText).joinToString("\n")
        val url = extractFirstUrl(sharedText) ?: extractFirstUrl(ocrText)
        val tags = tagger.classify(text, url, source)
        val id = repo.add(
            SaveDraft(
                sourceApp = source,
                url = url,
                body = stripUrl(sharedText, url),
                localImagePath = localPath,
                ocrText = ocrText?.takeIf { it.isNotBlank() },
                type = tags.type,
                intent = tags.intent,
                tags = if (isVideoFrame) tags.tags + Save.VIDEO_TAG else tags.tags,
            ),
        )
        return CaptureResult(id, duplicate = false)
    }

    /** "Refresh preview" in the detail screen: fetches the link preview again. */
    suspend fun refreshPreview(saveId: Long): Job? {
        val save = repo.getSave(saveId) ?: return null
        val url = save.url ?: return null
        return enrich(saveId, url, save.sourceApp, save.body)
    }

    private fun enrich(id: Long, url: String, source: SourceApp, body: String?): Job? {
        val fetcher = fetcher ?: return null
        return backgroundScope.launch {
            val meta = fetcher.fetch(url, source)
            val imageUrl = meta?.imageUrl ?: youtubeThumbnailUrl(url)
            if (meta != null) {
                repo.updateMetadata(id, meta.title ?: body?.lineSequence()?.firstOrNull(), meta.author, imageUrl)
                val text = listOfNotNull(body, meta.title, meta.description).joinToString("\n")
                val result = tagger.classify(text, url, source)
                repo.applyAutoClassification(id, result.type, result.intent, result.tags)
            } else if (imageUrl != null) {
                repo.setThumbnailUrl(id, imageUrl)
            }
            // Keep a local copy so the preview survives expiring CDN links and works offline.
            val store = thumbnails
            if (imageUrl != null && store != null) {
                store.download(imageUrl)?.let { path -> repo.setThumbnailPath(id, path) }
            }
        }
    }
}
