package dev.mudasir.savebox.capture

import dev.mudasir.savebox.data.SaveRepository
import dev.mudasir.savebox.model.SaveDraft
import dev.mudasir.savebox.model.SaveStatus
import dev.mudasir.savebox.model.SourceApp
import dev.mudasir.savebox.tagging.Tagger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class CaptureResult(val saveId: Long, val duplicate: Boolean)

/**
 * Turns whatever was shared into a save in under a second (tags come from the text we already have),
 * then enriches it in the background with the link preview.
 */
class CaptureService(
    private val repo: SaveRepository,
    private val tagger: Tagger,
    private val fetcher: LinkMetadataFetcher?,
    private val backgroundScope: CoroutineScope,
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
                type = tags.type,
                intent = tags.intent,
                tags = tags.tags,
            ),
        )
        if (url != null) enrich(id, url, source, body)
        return CaptureResult(id, duplicate = false)
    }

    /** An image already copied into app storage, with any text the on-device OCR found in it. */
    suspend fun captureImage(
        localPath: String,
        ocrText: String?,
        source: SourceApp,
        sharedText: String? = null,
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
                tags = tags.tags,
            ),
        )
        return CaptureResult(id, duplicate = false)
    }

    private fun enrich(id: Long, url: String, source: SourceApp, body: String?): Job? {
        val fetcher = fetcher ?: return null
        return backgroundScope.launch {
            val meta = fetcher.fetch(url, source) ?: return@launch
            repo.updateMetadata(id, meta.title ?: body?.lineSequence()?.firstOrNull(), meta.author, meta.imageUrl)
            val text = listOfNotNull(body, meta.title, meta.description).joinToString("\n")
            val result = tagger.classify(text, url, source)
            repo.applyAutoClassification(id, result.type, result.intent, result.tags)
        }
    }
}
