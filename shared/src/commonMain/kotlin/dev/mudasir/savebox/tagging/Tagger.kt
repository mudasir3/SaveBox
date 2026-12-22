package dev.mudasir.savebox.tagging

import dev.mudasir.savebox.model.SaveIntent
import dev.mudasir.savebox.model.SaveType
import dev.mudasir.savebox.model.SourceApp

data class TagResult(
    val type: SaveType,
    val intent: SaveIntent,
    val tags: List<String>,
)

/**
 * Classifies a save into a type, an intent and topic tags.
 * v0.1 ships an offline keyword tagger; an LLM-backed tagger can implement the same interface later.
 */
interface Tagger {
    fun classify(text: String, url: String?, source: SourceApp): TagResult
}

class RuleBasedTagger : Tagger {

    private val typeKeywords: List<Pair<SaveType, List<String>>> = listOf(
        SaveType.JOB to listOf(
            "hiring", "we're hiring", "we are hiring", "job opening", "vacancy", "vacancies", "apply now",
            "open position", "open role", "job alert", "recruiting", "career opportunity", "salary",
            "full-time", "full time", "part-time", "internship", "remote role", "send your cv", "send cv",
        ),
        SaveType.RECIPE to listOf(
            "recipe", "ingredients", "tbsp", "tsp", "teaspoon", "tablespoon", "bake", "baking", "oven",
            "cups of", "marinate", "preheat", "cook for", "biryani", "karahi", "dessert", "how to make",
        ),
        SaveType.WORKOUT to listOf(
            "workout", "exercise", "reps", "sets", "gym", "abs", "cardio", "hiit", "squat", "push-up",
            "pushup", "stretch", "fat loss", "muscle", "leg day", "training plan",
        ),
        SaveType.PLACE to listOf(
            "restaurant", "cafe", "café", "must visit", "hidden gem", "location:", "📍", "best food in",
            "places to visit", "travel guide", "hotel", "resort", "itinerary", "road trip", "where to eat",
            "food street", "hunza", "skardu", "naran", "murree",
        ),
        SaveType.PRODUCT to listOf(
            "price", "buy now", "order now", "shop now", "discount", "% off", "sale", "free delivery",
            "cash on delivery", "dm to order", "link in bio", "rs.", "pkr", "amazon", "daraz", "review of",
            "unboxing", "worth it",
        ),
        SaveType.EVENT to listOf(
            "webinar", "register now", "registration", "tickets", "event on", "join us on", "meetup",
            "conference", "summit", "workshop", "live session", "rsvp",
        ),
        SaveType.TUTORIAL to listOf(
            "how to", "tutorial", "step by step", "step-by-step", "guide", "tips", "tip:", "learn",
            "course", "explained", "cheat sheet", "cheatsheet", "roadmap", "best practices", "kotlin",
            "android", "jetpack compose", "python", "javascript", "interview questions", "hack",
        ),
        SaveType.QUOTE to listOf("quote", "quotes", "\" —", "\" -", "words to live by", "motivation"),
        SaveType.MEME to listOf("meme", "😂", "🤣", "lol", "lmao", "relatable", "funny"),
        SaveType.ARTICLE to listOf("read more", "article", "blog post", "newsletter", "thread", "🧵", "report"),
        SaveType.IDEA to listOf("idea", "inspiration", "aesthetic", "moodboard", "design inspo", "inspo"),
    )

    private val topicKeywords: Map<String, List<String>> = mapOf(
        "android" to listOf("android", "jetpack compose", "compose ui"),
        "kotlin" to listOf("kotlin", "kmp", "multiplatform"),
        "ai" to listOf(" ai ", "ai-", "llm", "chatgpt", "claude", "gpt", "machine learning", "genai", "prompt"),
        "career" to listOf("career", "interview", "resume", "cv ", "linkedin", "promotion", "salary"),
        "food" to listOf("food", "recipe", "restaurant", "cafe", "biryani", "burger", "pizza", "karahi"),
        "travel" to listOf("travel", "trip", "hotel", "itinerary", "hunza", "skardu", "visa", "flight"),
        "fitness" to listOf("workout", "gym", "fitness", "exercise", "diet", "protein"),
        "cricket" to listOf("cricket", "psl", "batting", "bowling", "wicket"),
        "football" to listOf("football", "premier league", "champions league", "goal", "messi", "ronaldo"),
        "finance" to listOf("finance", "invest", "stocks", "crypto", "budget", "savings", "trading"),
        "design" to listOf("design", "ui/ux", "figma", "typography", "branding"),
        "productivity" to listOf("productivity", "habit", "focus", "notion", "time management"),
        "business" to listOf("startup", "business", "founder", "marketing", "sales", "saas"),
    )

    override fun classify(text: String, url: String?, source: SourceApp): TagResult {
        val haystack = " " + listOfNotNull(text, url).joinToString(" ").lowercase() + " "

        val type = typeKeywords
            .map { (type, words) -> type to words.count { haystack.contains(it) } }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
            ?: defaultType(source, url)

        val tags = buildList {
            addAll(hashtags(text))
            topicKeywords.forEach { (topic, words) -> if (words.any { haystack.contains(it) }) add(topic) }
        }.distinct().take(8)

        return TagResult(type = type, intent = intentFor(type, source), tags = tags)
    }

    private fun defaultType(source: SourceApp, url: String?): SaveType = when {
        source == SourceApp.WEB && url != null -> SaveType.ARTICLE
        source == SourceApp.LINKEDIN -> SaveType.ARTICLE
        else -> SaveType.OTHER
    }

    private fun intentFor(type: SaveType, source: SourceApp): SaveIntent = when (type) {
        SaveType.RECIPE, SaveType.WORKOUT -> SaveIntent.TRY
        SaveType.PLACE, SaveType.EVENT -> SaveIntent.VISIT
        SaveType.PRODUCT -> SaveIntent.BUY
        SaveType.JOB -> SaveIntent.APPLY
        SaveType.TUTORIAL -> if (source.isVideo) SaveIntent.WATCH else SaveIntent.READ
        SaveType.ARTICLE -> SaveIntent.READ
        SaveType.QUOTE, SaveType.MEME, SaveType.IDEA -> SaveIntent.INSPIRATION
        SaveType.OTHER -> if (source.isVideo) SaveIntent.WATCH else SaveIntent.REFERENCE
    }

    private fun hashtags(text: String): List<String> =
        Regex("#([\\p{L}\\p{N}_]{2,30})").findAll(text)
            .map { it.groupValues[1].lowercase() }
            .take(5)
            .toList()
}
