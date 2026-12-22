package dev.mudasir.savebox.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mudasir.savebox.model.Save
import dev.mudasir.savebox.model.SaveIntent
import dev.mudasir.savebox.model.SaveType
import dev.mudasir.savebox.model.SourceApp
import dev.mudasir.savebox.ui.LibraryFilter
import dev.mudasir.savebox.ui.SortOrder
import dev.mudasir.savebox.ui.StatusGroup
import dev.mudasir.savebox.ui.components.ChipRow
import dev.mudasir.savebox.ui.components.EmptyState
import dev.mudasir.savebox.ui.components.SaveCard
import dev.mudasir.savebox.ui.components.SectionLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    saves: List<Save>,
    filter: LibraryFilter,
    onFilterChange: (LibraryFilter) -> Unit,
    onOpen: (Long) -> Unit,
    contentPadding: PaddingValues,
) {
    var showFilters by remember { mutableStateOf(false) }
    val results = filter.apply(saves)

    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = filter.query,
                onValueChange = { onFilterChange(filter.copy(query = it)) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Search captions, text in screenshots, notes…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (filter.query.isNotEmpty()) {
                        IconButton(onClick = { onFilterChange(filter.copy(query = "")) }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
            )
            IconButton(onClick = { showFilters = true }) {
                BadgedBox(badge = { if (filter.activeCount > 0) Badge { Text("${filter.activeCount}") } }) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Filters")
                }
            }
        }

        ChipRow(
            options = StatusGroup.entries,
            selected = { it == filter.status },
            label = { it.label },
            onToggle = { onFilterChange(filter.copy(status = it)) },
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${results.size} saves",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            SortOrder.entries.forEach { order ->
                TextButton(onClick = { onFilterChange(filter.copy(sort = order)) }) {
                    Text(
                        order.label,
                        color = if (order == filter.sort) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }

        if (results.isEmpty()) {
            EmptyState(
                title = if (saves.isEmpty()) "Nothing saved yet" else "No matches",
                message = if (saves.isEmpty()) "Share a post to SaveBox to get started." else "Try fewer filters or a different search.",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = contentPadding.calculateBottomPadding() + 88.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(results, key = { it.id }) { save -> SaveCard(save = save, onClick = { onOpen(save.id) }) }
            }
        }
    }

    if (showFilters) {
        val allTags = saves.flatMap { it.tags }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(30).map { it.key }
        ModalBottomSheet(onDismissRequest = { showFilters = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Filters", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        onFilterChange(filter.copy(sources = emptySet(), types = emptySet(), intents = emptySet(), tag = null))
                    }) { Text("Clear all") }
                }
                SectionLabel("Source")
                ChipRow(
                    options = SourceApp.entries,
                    selected = { it in filter.sources },
                    label = { it.label },
                    onToggle = { onFilterChange(filter.copy(sources = filter.sources.toggle(it))) },
                )
                SectionLabel("Type")
                ChipRow(
                    options = SaveType.entries,
                    selected = { it in filter.types },
                    label = { it.label },
                    onToggle = { onFilterChange(filter.copy(types = filter.types.toggle(it))) },
                )
                SectionLabel("Intent")
                ChipRow(
                    options = SaveIntent.entries,
                    selected = { it in filter.intents },
                    label = { it.label },
                    onToggle = { onFilterChange(filter.copy(intents = filter.intents.toggle(it))) },
                )
                if (allTags.isNotEmpty()) {
                    SectionLabel("Topic")
                    ChipRow(
                        options = allTags,
                        selected = { it == filter.tag },
                        label = { "#$it" },
                        onToggle = { onFilterChange(filter.copy(tag = if (filter.tag == it) null else it)) },
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item
