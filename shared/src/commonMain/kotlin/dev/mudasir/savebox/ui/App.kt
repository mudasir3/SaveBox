package dev.mudasir.savebox.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.mudasir.savebox.model.SaveStatus
import dev.mudasir.savebox.notes.VaultState
import dev.mudasir.savebox.ui.screens.DetailScreen
import dev.mudasir.savebox.ui.screens.NoteEditorScreen
import dev.mudasir.savebox.ui.screens.NotesScreen
import dev.mudasir.savebox.ui.screens.VaultMediaScreen
import dev.mudasir.savebox.ui.screens.InboxScreen
import dev.mudasir.savebox.ui.screens.LibraryScreen
import dev.mudasir.savebox.ui.screens.ReviewScreen
import dev.mudasir.savebox.ui.screens.SettingsScreen
import kotlinx.coroutines.launch

private data class Tab(val screen: Screen, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Screen.Inbox, "Inbox", Icons.Filled.Home),
    Tab(Screen.Library, "Library", Icons.Filled.Search),
    Tab(Screen.Notes, "Notes", Icons.Filled.Edit),
    Tab(Screen.Review, "Review", Icons.Filled.Refresh),
    Tab(Screen.Settings, "Settings", Icons.Filled.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveBoxApp(deps: AppDependencies, navigator: Navigator) {
    val saves by remember { deps.repository.observeSaves() }.collectAsState(initial = emptyList())
    var filter by remember { mutableStateOf(LibraryFilter()) }
    var showQuickAdd by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val screen = navigator.current
    val newCount = saves.count { it.status == SaveStatus.NEW }
    val vault by deps.notes.vault.collectAsState()
    val showMessage: (String) -> Unit = { text -> scope.launch { snackbar.showSnackbar(text) } }

    // While protected notes are decrypted on screen: no screenshots, blank recent-apps preview.
    LaunchedEffect(vault) { deps.platform.setScreenSecure(vault is VaultState.Unlocked) }

    SaveBoxTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            when (screen) {
                                Screen.Inbox -> "Inbox"
                                Screen.Library -> "Library"
                                Screen.Review -> "Weekly review"
                                Screen.Settings -> "Settings"
                                Screen.Notes -> "Notes"
                                is Screen.Detail -> "Save"
                                is Screen.VaultMedia -> "Protected media"
                                is Screen.NoteEditor -> when {
                                    screen.noteId == null -> "New note"
                                    else -> "Note"
                                }
                            },
                        )
                    },
                    navigationIcon = {
                        if (screen is Screen.Detail || screen is Screen.NoteEditor || screen is Screen.VaultMedia) {
                            IconButton(onClick = { navigator.pop() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                )
            },
            bottomBar = {
                if (screen !is Screen.Detail && screen !is Screen.NoteEditor && screen !is Screen.VaultMedia) {
                    NavigationBar {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = screen == tab.screen,
                                onClick = { navigator.selectTab(tab.screen) },
                                icon = {
                                    if (tab.screen == Screen.Inbox && newCount > 0) {
                                        BadgedBox(badge = { Badge { Text("$newCount") } }) { Icon(tab.icon, contentDescription = null) }
                                    } else {
                                        Icon(tab.icon, contentDescription = null)
                                    }
                                },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (screen == Screen.Inbox || screen == Screen.Library) {
                    FloatingActionButton(onClick = { showQuickAdd = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "Add")
                    }
                }
                if (screen == Screen.Notes) {
                    FloatingActionButton(onClick = { navigator.push(Screen.NoteEditor(noteId = null)) }) {
                        Icon(Icons.Filled.Add, contentDescription = "New note")
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            val open: (Long) -> Unit = { navigator.push(Screen.Detail(it)) }
            when (screen) {
                Screen.Inbox -> InboxScreen(saves, deps, open, padding)
                Screen.Library -> LibraryScreen(saves, filter, { filter = it }, open, padding)
                Screen.Review -> ReviewScreen(deps, open, padding)
                Screen.Settings -> SettingsScreen(saves, deps, padding)
                is Screen.Detail -> DetailScreen(screen.saveId, deps, onDeleted = { navigator.pop() }, contentPadding = padding)
                Screen.Notes -> NotesScreen(
                    deps = deps,
                    onOpen = { note -> navigator.push(Screen.NoteEditor(note.id, note.isProtected)) },
                    onMessage = showMessage,
                    contentPadding = padding,
                )
                is Screen.NoteEditor -> NoteEditorScreen(
                    noteId = screen.noteId,
                    startProtected = screen.protected,
                    deps = deps,
                    onDone = { if (navigator.current == screen) navigator.pop() },
                    onMessage = showMessage,
                    onSavedNew = { id -> navigator.replaceTop(Screen.NoteEditor(id, protected = true)) },
                    onOpenMedia = { navigator.push(Screen.VaultMedia(it.noteId, it.id)) },
                    contentPadding = padding,
                )
                is Screen.VaultMedia -> VaultMediaScreen(
                    noteId = screen.noteId,
                    attachmentId = screen.attachmentId,
                    deps = deps,
                    onDone = { if (navigator.current == screen) navigator.pop() },
                    contentPadding = padding,
                )
            }
        }

        if (showQuickAdd) {
            QuickAddDialog(
                onDismiss = { showQuickAdd = false },
                onSave = { text ->
                    showQuickAdd = false
                    scope.launch {
                        val result = deps.capture.captureText(text)
                        snackbar.showSnackbar(
                            when {
                                result == null -> "Nothing to save"
                                result.duplicate -> "Already saved — moved back to active"
                                else -> "Saved"
                            },
                        )
                    }
                },
                onImportPhotos = {
                    showQuickAdd = false
                    deps.platform.pickImages()
                },
            )
        }
    }
}

@Composable
private fun QuickAddDialog(onDismiss: () -> Unit, onSave: (String) -> Unit, onImportPhotos: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to SaveBox") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Paste a link or write a note") },
                    minLines = 3,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onImportPhotos, modifier = Modifier.fillMaxWidth()) {
                    Text("Import screenshots / photos")
                }
                Text(
                    "Text in images is read on your phone and becomes searchable.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
