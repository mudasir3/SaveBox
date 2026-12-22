package dev.mudasir.savebox.model

enum class SourceApp(val label: String, val isVideo: Boolean) {
    INSTAGRAM("Instagram", true),
    TIKTOK("TikTok", true),
    FACEBOOK("Facebook", true),
    LINKEDIN("LinkedIn", false),
    YOUTUBE("YouTube", true),
    X("X", false),
    REDDIT("Reddit", false),
    WEB("Web", false),
    SCREENSHOT("Screenshot", false),
    GALLERY("Gallery", false),
    NOTE("Note", false);

    companion object {
        fun parse(value: String): SourceApp = entries.firstOrNull { it.name == value } ?: WEB
    }
}

enum class SaveType(val label: String) {
    RECIPE("Recipe"),
    PLACE("Place"),
    PRODUCT("Product"),
    JOB("Job"),
    TUTORIAL("Tutorial"),
    ARTICLE("Article"),
    QUOTE("Quote"),
    MEME("Meme"),
    WORKOUT("Workout"),
    EVENT("Event"),
    IDEA("Idea"),
    OTHER("Other");

    companion object {
        fun parse(value: String): SaveType = entries.firstOrNull { it.name == value } ?: OTHER
    }
}

enum class SaveIntent(val label: String) {
    WATCH("To watch"),
    READ("To read"),
    BUY("To buy"),
    TRY("To try"),
    VISIT("To visit"),
    APPLY("To apply"),
    INSPIRATION("Inspiration"),
    REFERENCE("Reference");

    companion object {
        fun parse(value: String): SaveIntent = entries.firstOrNull { it.name == value } ?: REFERENCE
    }
}

enum class SaveStatus(val label: String) {
    NEW("New"),
    ACTIVE("Active"),
    DONE("Done"),
    ARCHIVED("Archived");

    val isOpen: Boolean get() = this == NEW || this == ACTIVE

    companion object {
        fun parse(value: String): SaveStatus = entries.firstOrNull { it.name == value } ?: NEW
    }
}

data class Save(
    val id: Long,
    val sourceApp: SourceApp,
    val url: String?,
    val title: String?,
    val body: String?,
    val author: String?,
    val thumbnailUrl: String?,
    /** Local copy of the preview image (downloaded thumbnail or a cover you picked). */
    val thumbnailPath: String?,
    val localImagePath: String?,
    val ocrText: String?,
    val note: String?,
    val type: SaveType,
    val intent: SaveIntent,
    val status: SaveStatus,
    val keepForever: Boolean,
    val userEdited: Boolean,
    val remindAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
    val lastTouchedAt: Long,
    val tags: List<String>,
) {
    /** Best single line to show for this save in a list. */
    val displayTitle: String
        get() = listOfNotNull(title, body, ocrText, note, url)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?.lineSequence()?.first()
            ?.take(140)
            ?: "Untitled save"

    /** Everything searchable, lower-cased. */
    val searchText: String
        get() = listOfNotNull(title, body, author, ocrText, note, url, tags.joinToString(" "))
            .joinToString("\n")
            .lowercase()

    /** Your own image first, then the cached preview, then the remote preview URL. */
    val previewImage: String?
        get() = localImagePath?.let { "file://$it" } ?: thumbnailPath?.let { "file://$it" } ?: thumbnailUrl

    /** Shows a play badge on the preview. */
    val isVideo: Boolean
        get() = sourceApp.isVideo || VIDEO_TAG in tags

    companion object {
        const val VIDEO_TAG = "video"
    }
}

/** Input for a new save before it gets an id. */
data class SaveDraft(
    val sourceApp: SourceApp,
    val url: String? = null,
    val title: String? = null,
    val body: String? = null,
    val author: String? = null,
    val thumbnailUrl: String? = null,
    val localImagePath: String? = null,
    val ocrText: String? = null,
    val note: String? = null,
    val type: SaveType = SaveType.OTHER,
    val intent: SaveIntent = SaveIntent.REFERENCE,
    val tags: List<String> = emptyList(),
)
