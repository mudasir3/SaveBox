package dev.mudasir.savebox.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mudasir.savebox.notes.Note
import dev.mudasir.savebox.notes.UnlockResult
import dev.mudasir.savebox.notes.VaultAvailability
import dev.mudasir.savebox.notes.VaultState
import dev.mudasir.savebox.ui.AppDependencies
import dev.mudasir.savebox.util.relativeTime
import kotlinx.coroutines.launch

/** Notes whose title or body contains [query] (any case). Locked protected notes never match. */
fun filterNotes(notes: List<Note>, query: String): List<Note> {
    val q = query.trim()
    if (q.isEmpty()) return notes
    return notes.filter { !it.locked && (it.title.contains(q, ignoreCase = true) || it.body.contains(q, ignoreCase = true)) }
}

/** User-facing text for an unlock that didn't happen; null when there is nothing to say. */
fun unlockMessage(result: UnlockResult): String? = when (result) {
    UnlockResult.UNLOCKED, UnlockResult.CANCELLED -> null
    UnlockResult.NO_SCREEN_LOCK -> "Set a screen lock (PIN, pattern or password) in Android settings to use protected notes."
    UnlockResult.KEY_LOST ->
        "This phone's screen lock was removed or reset, so Android deleted the key. Existing protected notes can't be opened."
}

@Composable
fun NotesScreen(
    deps: AppDependencies,
    onOpen: (Note) -> Unit,
    onMessage: (String) -> Unit,
    contentPadding: PaddingValues,
) {
    val notes by remember { deps.notes.observeNotes() }.collectAsState(initial = emptyList())
    val mediaCounts by remember { deps.media.observeCounts() }.collectAsState(initial = emptyMap())
    val vault by deps.notes.vault.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    val plain = filterNotes(notes.filter { !it.isProtected }, query)
    val protectedNotes = notes.filter { it.isProtected }
    val unlocked = vault is VaultState.Unlocked
    val shownProtected = filterNotes(protectedNotes, query)

    val unlock: () -> Unit = {
        scope.launch { unlockMessage(deps.notes.unlock())?.let(onMessage) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 88.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text(if (unlocked) "Search notes" else "Search notes (unlock to include protected)") },
            )
        }

        item { ProtectedHeader(protectedNotes.size, vault, deps.notes.availability(), unlock, onLock = deps.notes::lock) }
        if (unlocked) {
            if (protectedNotes.isEmpty()) {
                item { Hint("Nothing here yet. Tap + and turn on “Protected” for passwords, PINs or account details.") }
            } else {
                items(shownProtected, key = { "p${it.id}" }) { note ->
                    NoteRow(note, mediaCount = mediaCounts[note.id] ?: 0, onClick = { onOpen(note) })
                }
            }
        }

        item { SectionLabelNoPad("Notes") }
        if (notes.none { !it.isProtected }) {
            item { Hint("No notes yet. Tap + to write one.") }
        } else if (plain.isEmpty()) {
            item { Hint("No notes match “${query.trim()}”.") }
        } else {
            items(plain, key = { "n${it.id}" }) { note -> NoteRow(note, onClick = { onOpen(note) }) }
        }
    }
}

@Composable
private fun ProtectedHeader(
    count: Int,
    vault: VaultState,
    availability: VaultAvailability,
    onUnlock: () -> Unit,
    onLock: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Protected notes", style = MaterialTheme.typography.titleSmall)
                Text(
                    when {
                        vault is VaultState.KeyLost -> "Can't be opened on this phone any more"
                        availability == VaultAvailability.NO_SCREEN_LOCK -> "Needs a screen lock on this phone"
                        vault is VaultState.Unlocked -> "Unlocked · locks when you leave the app"
                        count == 0 -> "Encrypted, for passwords and credentials"
                        count == 1 -> "1 note · encrypted"
                        else -> "$count notes · encrypted"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            when (vault) {
                is VaultState.Unlocked -> OutlinedButton(onClick = onLock) { Text("Lock") }
                VaultState.Locked -> FilledTonalButton(onClick = onUnlock) { Text("Unlock") }
                VaultState.KeyLost -> Unit
            }
        }
    }
}

@Composable
private fun NoteRow(note: Note, mediaCount: Long = 0, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (note.isProtected) {
                    Icon(Icons.Filled.Lock, contentDescription = "Protected", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    note.title.ifBlank { note.body.lineSequence().firstOrNull { it.isNotBlank() } ?: "Untitled" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (note.pinned) Icon(Icons.Filled.Star, contentDescription = "Pinned", modifier = Modifier.size(16.dp))
            }
            // Protected bodies are never previewed in the list, only inside the note.
            if (!note.isProtected && note.title.isNotBlank() && note.body.isNotBlank()) {
                Text(
                    note.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                if (mediaCount > 0) "${relativeTime(note.updatedAt)} · $mediaCount encrypted photo/video" else relativeTime(note.updatedAt),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

@Composable
private fun SectionLabelNoPad(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 12.dp),
    )
}

