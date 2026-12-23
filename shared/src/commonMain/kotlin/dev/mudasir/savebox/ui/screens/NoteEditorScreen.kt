package dev.mudasir.savebox.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.mudasir.savebox.notes.Attachment
import dev.mudasir.savebox.notes.NoteSaveResult
import kotlinx.coroutines.flow.flowOf
import dev.mudasir.savebox.notes.VaultState
import dev.mudasir.savebox.ui.AppDependencies
import kotlinx.coroutines.launch

/**
 * Write or edit a note. Protected notes are only shown while the vault is unlocked; if it locks
 * (you left the app) the editor closes rather than keep secrets on screen.
 */
@Composable
fun NoteEditorScreen(
    noteId: Long?,
    startProtected: Boolean,
    deps: AppDependencies,
    onDone: () -> Unit,
    onMessage: (String) -> Unit,
    /** A new note was saved so media could be added: the editor becomes that note's editor. */
    onSavedNew: (Long) -> Unit,
    onOpenMedia: (Attachment) -> Unit,
    contentPadding: PaddingValues,
) {
    val notes by remember { deps.notes.observeNotes() }.collectAsState(initial = null)
    val vault by deps.notes.vault.collectAsState()
    val existing = notes?.firstOrNull { it.id == noteId }
    val scope = rememberCoroutineScope()

    var loaded by rememberSaveable(noteId) { mutableStateOf(noteId == null) }
    var title by rememberSaveable(noteId) { mutableStateOf("") }
    var body by rememberSaveable(noteId) { mutableStateOf("") }
    var isProtected by rememberSaveable(noteId) { mutableStateOf(startProtected) }
    var hidden by rememberSaveable(noteId) { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    // Fill the fields once the note (and, for protected ones, its decrypted text) is available.
    LaunchedEffect(existing, loaded) {
        if (!loaded && existing != null && !existing.locked) {
            title = existing.title
            body = existing.body
            isProtected = existing.isProtected
            loaded = true
        }
    }
    // A protected note whose vault locked (or that was deleted) shouldn't stay on screen.
    val wasProtected = existing?.isProtected == true
    LaunchedEffect(vault, notes) {
        if (noteId != null && notes != null && existing == null) onDone()
        if (wasProtected && vault !is VaultState.Unlocked) onDone()
    }
    // No screenshots / recents thumbnail while a protected note is open.
    val secure = isProtected || wasProtected
    DisposableEffect(secure) {
        if (secure) deps.platform.setScreenSecure(true)
        onDispose { deps.platform.setScreenSecure(deps.notes.vault.value is VaultState.Unlocked) }
    }

    if (!loaded) return

    Column(
        Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(TITLE_MAX) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Title") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        OutlinedTextField(
            value = body,
            onValueChange = { body = it.take(BODY_MAX) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(if (isProtected) "Secret (password, PIN, details…)" else "Note") },
            minLines = 6,
            // Protected: start hidden, no autocorrect or keyboard learning.
            visualTransformation = if (isProtected && hidden) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = if (isProtected) {
                KeyboardOptions(autoCorrectEnabled = false)
            } else {
                KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            },
        )

        if (isProtected) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { hidden = !hidden }) { Text(if (hidden) "Show" else "Hide") }
                OutlinedButton(onClick = { deps.platform.copyToClipboard(body, sensitive = true) }, enabled = body.isNotEmpty()) {
                    Text("Copy")
                }
            }
        } else if (body.isNotEmpty()) {
            OutlinedButton(onClick = { deps.platform.copyToClipboard(body, sensitive = false) }) { Text("Copy") }
        }

        if (isProtected) {
            val attachments by remember(noteId) { noteId?.let(deps.media::observe) ?: flowOf(emptyList()) }
                .collectAsState(initial = emptyList())
            Text("Encrypted photos & videos", style = MaterialTheme.typography.titleSmall)
            if (attachments.isNotEmpty()) VaultMediaGrid(attachments, deps, onOpenMedia)
            OutlinedButton(
                enabled = !saving,
                onClick = {
                    if (noteId != null) {
                        deps.platform.pickVaultMedia(noteId)
                    } else {
                        // Media belongs to a saved note: save this one first, then open the picker.
                        saving = true
                        scope.launch {
                            val result = deps.notes.save(null, title.ifBlank { "Private media" }, body, protected = true)
                            saving = false
                            when (result) {
                                is NoteSaveResult.Saved -> {
                                    onSavedNew(result.id)
                                    deps.platform.pickVaultMedia(result.id)
                                }
                                is NoteSaveResult.NotSaved ->
                                    onMessage(unlockMessage(result.reason) ?: "Unlock to add encrypted media")
                                else -> Unit
                            }
                        }
                    }
                },
            ) { Text("Add photos / videos") }
            Text(
                "Copies are encrypted into SaveBox. The originals stay in your gallery — delete them there if they shouldn't be visible.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Protected", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Encrypted on this phone. Opens only with your fingerprint, face or screen-lock PIN.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = isProtected, onCheckedChange = { isProtected = it }, enabled = !saving)
        }

        Button(
            onClick = {
                saving = true
                scope.launch {
                    val result = deps.notes.save(noteId, title, body, isProtected)
                    saving = false
                    when (result) {
                        is NoteSaveResult.Saved -> onDone()
                        NoteSaveResult.Empty -> onMessage("Write something first")
                        NoteSaveResult.HasEncryptedMedia ->
                            onMessage("This note has encrypted photos/videos. Delete them before turning protection off.")
                        is NoteSaveResult.NotSaved -> onMessage(unlockMessage(result.reason) ?: "Not saved — unlock to save a protected note")
                    }
                }
            },
            enabled = !saving,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (saving) "Saving…" else "Save") }

        if (existing != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { scope.launch { deps.notes.setPinned(existing.id, !existing.pinned) } }) {
                    Text(if (existing.pinned) "Unpin" else "Pin to top")
                }
                TextButton(onClick = { confirmDelete = true }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this note?") },
            text = { Text(if (existing.isProtected) "It will be gone for good — there is no copy anywhere else." else "This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        deps.notes.delete(existing.id)
                        onDone()
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

private const val TITLE_MAX = 120
private const val BODY_MAX = 20_000
