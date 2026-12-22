package dev.mudasir.savebox.capture

import dev.mudasir.savebox.model.SourceApp

private val urlRegex = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

/** First http(s) link in [text], with trailing punctuation trimmed. */
fun extractFirstUrl(text: String?): String? =
    text?.let { urlRegex.find(it)?.value?.trimEnd('.', ',', ')', ']', '!', '?', ';', ':') }

/** Shared text with the link removed, e.g. "Check this out https://… " -> "Check this out". */
fun stripUrl(text: String?, url: String?): String? {
    if (text == null) return null
    val cleaned = if (url != null) text.replace(url, "") else text
    return cleaned.trim().takeIf { it.isNotEmpty() }
}

fun detectSource(url: String?): SourceApp {
    if (url == null) return SourceApp.NOTE
    val host = hostOf(url) ?: return SourceApp.WEB
    return when {
        host.endsWith("instagram.com") || host == "instagr.am" -> SourceApp.INSTAGRAM
        host.endsWith("tiktok.com") -> SourceApp.TIKTOK
        host.endsWith("facebook.com") || host == "fb.watch" || host == "fb.com" || host.endsWith("fb.me") -> SourceApp.FACEBOOK
        host.endsWith("linkedin.com") || host == "lnkd.in" -> SourceApp.LINKEDIN
        host.endsWith("youtube.com") || host == "youtu.be" -> SourceApp.YOUTUBE
        host == "x.com" || host.endsWith(".x.com") || host.endsWith("twitter.com") || host == "t.co" -> SourceApp.X
        host.endsWith("reddit.com") || host == "redd.it" -> SourceApp.REDDIT
        else -> SourceApp.WEB
    }
}

fun hostOf(url: String): String? =
    Regex("""^https?://([^/:?#]+)""", RegexOption.IGNORE_CASE).find(url)
        ?.groupValues?.get(1)?.lowercase()?.removePrefix("www.")?.removePrefix("m.")
