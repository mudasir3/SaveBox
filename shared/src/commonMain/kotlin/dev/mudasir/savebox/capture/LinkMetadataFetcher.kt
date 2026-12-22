package dev.mudasir.savebox.capture

import dev.mudasir.savebox.model.SourceApp
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class LinkMetadata(
    val title: String? = null,
    val description: String? = null,
    val imageUrl: String? = null,
    val author: String? = null,
)

/**
 * Best-effort preview for a link: public oEmbed endpoints (TikTok, YouTube) first, then Open Graph tags.
 * Some platforms (Instagram, Facebook) often hide previews behind a login; that's fine — the shared
 * text is already stored, so a missing preview never loses a save.
 */
class LinkMetadataFetcher(private val client: HttpClient, private val timeoutMs: Long = 8_000) {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetch(url: String, source: SourceApp): LinkMetadata? = withTimeoutOrNull(timeoutMs) {
        runCatching {
            val oembed = when (source) {
                SourceApp.TIKTOK -> oEmbed("https://www.tiktok.com/oembed?url=${url.encodeURLParameter()}")
                SourceApp.YOUTUBE -> oEmbed("https://www.youtube.com/oembed?format=json&url=${url.encodeURLParameter()}")
                else -> null
            }
            if (oembed?.title != null) return@runCatching oembed

            val response = client.get(url) {
                header(HttpHeaders.UserAgent, USER_AGENT)
                header(HttpHeaders.AcceptLanguage, "en")
            }
            if (!response.status.isSuccess()) return@runCatching null
            parseOpenGraph(response.bodyAsText().take(400_000))
        }.getOrNull()
    }

    private suspend fun oEmbed(endpoint: String): LinkMetadata? {
        val response = client.get(endpoint) { header(HttpHeaders.UserAgent, USER_AGENT) }
        if (!response.status.isSuccess()) return null
        val obj: JsonObject = json.parseToJsonElement(response.bodyAsText()).jsonObject
        fun field(name: String) = obj[name]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        return LinkMetadata(
            title = field("title"),
            imageUrl = field("thumbnail_url"),
            author = field("author_name"),
        )
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

        private val metaTag = Regex("<meta\\s[^>]*>", RegexOption.IGNORE_CASE)
        private val attr = Regex("""([a-zA-Z_:-]+)\s*=\s*("([^"]*)"|'([^']*)')""")
        private val titleTag = Regex("<title[^>]*>([^<]*)</title>", RegexOption.IGNORE_CASE)

        fun parseOpenGraph(html: String): LinkMetadata? {
            val metas = HashMap<String, String>()
            metaTag.findAll(html).forEach { match ->
                val attrs = attr.findAll(match.value).associate { m ->
                    m.groupValues[1].lowercase() to (m.groupValues[3].ifEmpty { m.groupValues[4] })
                }
                val key = (attrs["property"] ?: attrs["name"])?.lowercase() ?: return@forEach
                val content = attrs["content"]?.let(::decodeEntities)?.trim() ?: return@forEach
                if (content.isNotEmpty() && key !in metas) metas[key] = content
            }
            val title = metas["og:title"] ?: metas["twitter:title"]
                ?: titleTag.find(html)?.groupValues?.get(1)?.let(::decodeEntities)?.trim()?.takeIf { it.isNotEmpty() }
            val result = LinkMetadata(
                title = title,
                description = metas["og:description"] ?: metas["twitter:description"] ?: metas["description"],
                imageUrl = metas["og:image"] ?: metas["twitter:image"],
                author = metas["author"] ?: metas["article:author"] ?: metas["og:site_name"],
            )
            return result.takeIf { it.title != null || it.description != null || it.imageUrl != null }
        }

        fun decodeEntities(s: String): String =
            s.replace(Regex("&#(x?)([0-9a-fA-F]+);")) { m ->
                val code = if (m.groupValues[1].isNotEmpty()) m.groupValues[2].toIntOrNull(16) else m.groupValues[2].toIntOrNull()
                code?.let { codePointToString(it) } ?: m.value
            }
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")

        private fun codePointToString(cp: Int): String = when {
            cp < 0 || cp > 0x10FFFF -> ""
            cp < 0x10000 -> cp.toChar().toString()
            else -> {
                val v = cp - 0x10000
                charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
            }
        }
    }
}
