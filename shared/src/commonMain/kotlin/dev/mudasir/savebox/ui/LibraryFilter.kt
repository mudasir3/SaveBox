package dev.mudasir.savebox.ui

import dev.mudasir.savebox.model.Save
import dev.mudasir.savebox.model.SaveIntent
import dev.mudasir.savebox.model.SaveStatus
import dev.mudasir.savebox.model.SaveType
import dev.mudasir.savebox.model.SourceApp

enum class StatusGroup(val label: String) {
    OPEN("Open"),
    DONE("Done"),
    ARCHIVED("Archived"),
    ALL("All");

    fun matches(status: SaveStatus): Boolean = when (this) {
        OPEN -> status.isOpen
        DONE -> status == SaveStatus.DONE
        ARCHIVED -> status == SaveStatus.ARCHIVED
        ALL -> true
    }
}

enum class SortOrder(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    EXPIRING("Expiring soon"),
}

/** Every filter can be combined; empty sets mean "any". */
data class LibraryFilter(
    val query: String = "",
    val status: StatusGroup = StatusGroup.OPEN,
    val sources: Set<SourceApp> = emptySet(),
    val types: Set<SaveType> = emptySet(),
    val intents: Set<SaveIntent> = emptySet(),
    val tag: String? = null,
    val sort: SortOrder = SortOrder.NEWEST,
) {
    val activeCount: Int
        get() = sources.size + types.size + intents.size + (if (tag != null) 1 else 0)

    fun apply(saves: List<Save>): List<Save> {
        val terms = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val filtered = saves.filter { save ->
            status.matches(save.status) &&
                (sources.isEmpty() || save.sourceApp in sources) &&
                (types.isEmpty() || save.type in types) &&
                (intents.isEmpty() || save.intent in intents) &&
                (tag == null || tag in save.tags) &&
                (terms.isEmpty() || save.searchText.let { text -> terms.all { text.contains(it) } })
        }
        return when (sort) {
            SortOrder.NEWEST -> filtered.sortedByDescending { it.createdAt }
            SortOrder.OLDEST -> filtered.sortedBy { it.createdAt }
            SortOrder.EXPIRING -> filtered.sortedWith(compareBy<Save> { it.keepForever }.thenBy { it.lastTouchedAt })
        }
    }
}
