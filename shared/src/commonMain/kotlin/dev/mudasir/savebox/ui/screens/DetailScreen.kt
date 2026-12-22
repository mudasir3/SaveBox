package dev.mudasir.savebox.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.mudasir.savebox.model.Save
import dev.mudasir.savebox.model.SaveIntent
import dev.mudasir.savebox.model.SaveStatus
import dev.mudasir.savebox.model.SaveType
import dev.mudasir.savebox.ui.AppDependencies
import dev.mudasir.savebox.ui.components.ChipRow
import dev.mudasir.savebox.ui.components.EmptyState
import dev.mudasir.savebox.ui.components.PlayBadge
import dev.mudasir.savebox.ui.components.SectionLabel
import dev.mudasir.savebox.ui.components.SourceBadge
import dev.mudasir.savebox.util.ReminderPreset
import dev.mudasir.savebox.util.formatDateTime
import dev.mudasir.savebox.util.formatShortDate
import dev.mudasir.savebox.util.relativeTime
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(saveId: Long, deps: AppDependencies, onDeleted: () -> Unit, contentPadding: PaddingValues) {
    val save by remember(saveId) { deps.repository.observeSave(saveId) }.collectAsState(initial = null)
    LaunchedEffect(saveId) { deps.repository.markOpened(saveId) }

    val current = save
    if (current == null) {
        EmptyState("Not found", "This save was deleted.", Modifier.padding(contentPadding))
        return
    }
    DetailContent(current, deps, onDeleted, contentPadding)
}

@Composable
private fun DetailContent(save: Save, deps: AppDependencies, onDeleted: () -> Unit, contentPadding: PaddingValues) {
    val scope = rememberCoroutineScope()
    val repo = deps.repository
    var note by remember(save.id) { mutableStateOf(save.note.orEmpty()) }
    var tagsText by remember(save.id) { mutableStateOf(save.tags.joinToString(", ")) }
    var showReminderMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showOcr by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding() + 24.dp),
    ) {
        save.previewImage?.let { image ->
            Box(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = save.url != null) { save.url?.let(deps.platform::openUrl) },
                )
                if (save.isVideo) PlayBadge(size = 56)
            }
            Spacer(Modifier.height(12.dp))
        }

        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            SourceBadge(save.sourceApp, size = 32)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    listOfNotNull(save.sourceApp.label, save.author).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    "Saved ${relativeTime(save.createdAt)} · ${save.status.label}" +
                        if (save.keepForever) " · Kept forever" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(save.displayTitle, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
        val bodyText = save.body?.takeIf { it != save.displayTitle }
        if (!bodyText.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(bodyText, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp))
        }
        if (!save.ocrText.isNullOrBlank()) {
            TextButton(onClick = { showOcr = !showOcr }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(if (showOcr) "Hide text found in image" else "Show text found in image")
            }
            if (showOcr) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) {
                    Text(save.ocrText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            save.url?.let { url ->
                Button(onClick = { deps.platform.openUrl(url) }) { Text("Open original") }
            }
            OutlinedButton(onClick = { deps.platform.shareText(save.url ?: save.displayTitle) }) {
                Icon(Icons.Filled.Share, contentDescription = null)
                Text(" Share")
            }
        }

        if (save.localImagePath == null) {
            var refreshing by remember(save.id) { mutableStateOf(false) }
            Row(Modifier.padding(horizontal = 8.dp)) {
                if (save.url != null) {
                    TextButton(
                        enabled = !refreshing,
                        onClick = {
                            refreshing = true
                            scope.launch {
                                deps.capture.refreshPreview(save.id)?.join()
                                refreshing = false
                            }
                        },
                    ) { Text(if (refreshing) "Fetching preview…" else "Refresh preview") }
                }
                TextButton(onClick = { deps.platform.pickCoverImage(save.id) }) {
                    Text(if (save.previewImage == null) "Add cover image" else "Change cover image")
                }
            }
            if (save.previewImage == null && save.url != null) {
                Text(
                    "No preview available — ${save.sourceApp.label} may hide it behind a login. " +
                        "Take a screenshot of the post and set it as the cover.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }

        SectionLabel("Type")
        ChipRow(
            options = SaveType.entries,
            selected = { it == save.type },
            label = { it.label },
            onToggle = { type -> scope.launch { repo.setClassification(save.id, type, save.intent) } },
        )
        SectionLabel("Intent")
        ChipRow(
            options = SaveIntent.entries,
            selected = { it == save.intent },
            label = { it.label },
            onToggle = { intent -> scope.launch { repo.setClassification(save.id, save.type, intent) } },
        )

        SectionLabel("Topics")
        OutlinedTextField(
            value = tagsText,
            onValueChange = { tagsText = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text("kotlin, lahore food, career") },
            supportingText = { Text("Comma-separated. Saved when you tap Save changes.") },
        )
        SectionLabel("Note")
        OutlinedTextField(
            value = note,
            onValueChange = { note = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text("Why did you save this?") },
            minLines = 2,
        )
        val changed = note != save.note.orEmpty() || tagsText != save.tags.joinToString(", ")
        if (changed) {
            TextButton(
                onClick = {
                    scope.launch {
                        repo.setNote(save.id, note)
                        repo.setTags(save.id, tagsText.split(","))
                    }
                },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text("Save changes") }
        }

        SectionLabel("Finish it")
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (save.status != SaveStatus.DONE) {
                Button(onClick = { scope.launch { repo.setStatus(save.id, SaveStatus.DONE) } }) {
                    Icon(Icons.Filled.Check, contentDescription = null)
                    Text(" Done")
                }
            }
            if (save.status != SaveStatus.ARCHIVED) {
                OutlinedButton(onClick = { scope.launch { repo.setStatus(save.id, SaveStatus.ARCHIVED) } }) { Text("Archive") }
            }
            if (!save.status.isOpen) {
                OutlinedButton(onClick = { scope.launch { repo.setStatus(save.id, SaveStatus.ACTIVE) } }) { Text("Reopen") }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column {
                OutlinedButton(onClick = { showReminderMenu = true }) {
                    Icon(Icons.Filled.Notifications, contentDescription = null)
                    Text(if (save.remindAt != null) " ${formatDateTime(save.remindAt)}" else " Remind me")
                }
                DropdownMenu(expanded = showReminderMenu, onDismissRequest = { showReminderMenu = false }) {
                    ReminderPreset.entries.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.label) },
                            onClick = {
                                showReminderMenu = false
                                val at = preset.resolve()
                                scope.launch { repo.setReminder(save.id, at) }
                                deps.platform.scheduleReminder(save.id, at, save.displayTitle)
                            },
                        )
                    }
                    if (save.remindAt != null) {
                        DropdownMenuItem(
                            text = { Text("Remove reminder") },
                            onClick = {
                                showReminderMenu = false
                                scope.launch { repo.setReminder(save.id, null) }
                                deps.platform.cancelReminder(save.id)
                            },
                        )
                    }
                }
            }
            OutlinedButton(onClick = { scope.launch { repo.setKeepForever(save.id, !save.keepForever) } }) {
                Icon(Icons.Filled.Star, contentDescription = null)
                Text(if (save.keepForever) " Kept forever" else " Keep forever")
            }
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
            Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(" Delete permanently", color = MaterialTheme.colorScheme.error)
        }
        Text(
            "Created ${formatShortDate(save.createdAt)}" + (save.url?.let { "\n$it" } ?: ""),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this save?") },
            text = { Text("It will be removed from SaveBox for good. Archive it instead if you might want it later.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    deps.platform.cancelReminder(save.id)
                    scope.launch {
                        repo.delete(save.id)
                        onDeleted()
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
