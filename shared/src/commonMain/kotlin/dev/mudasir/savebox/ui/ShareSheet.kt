package dev.mudasir.savebox.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mudasir.savebox.model.SaveIntent
import dev.mudasir.savebox.model.SaveType
import dev.mudasir.savebox.ui.components.ChipRow
import dev.mudasir.savebox.ui.components.SectionLabel
import dev.mudasir.savebox.ui.components.Thumbnail
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface ShareState {
    data object Working : ShareState
    data class Saved(val saveIds: List<Long>, val duplicate: Boolean) : ShareState
    data class Failed(val message: String) : ShareState
}

/**
 * The small sheet shown over the app you shared from. Closes itself after a few seconds unless touched,
 * so saving stays a two-second action.
 */
@Composable
fun ShareSheet(state: ShareState, deps: AppDependencies, onClose: () -> Unit, onOpenApp: (Long) -> Unit) {
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(state, touched) {
        if (state !is ShareState.Working && !touched) {
            delay(if (state is ShareState.Failed) 3_000 else 2_500)
            onClose()
        }
    }

    SaveBoxTheme {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                tonalElevation = 6.dp,
                shadowElevation = 12.dp,
            ) {
                Column(Modifier.navigationBarsPadding().padding(vertical = 16.dp)) {
                    when (state) {
                        ShareState.Working -> Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(22.dp))
                            Spacer(Modifier.width(12.dp))
                            Text("Saving…")
                        }
                        is ShareState.Failed -> Text(state.message, modifier = Modifier.padding(16.dp))
                        is ShareState.Saved -> SavedContent(state, deps, onTouch = { touched = true }, onClose, onOpenApp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedContent(
    state: ShareState.Saved,
    deps: AppDependencies,
    onTouch: () -> Unit,
    onClose: () -> Unit,
    onOpenApp: (Long) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val firstId = state.saveIds.first()
    val save by remember(firstId) { deps.repository.observeSave(firstId) }.collectAsState(initial = null)
    var note by remember { mutableStateOf("") }

    val title = when {
        state.duplicate -> "Already in SaveBox — moved back to active"
        state.saveIds.size > 1 -> "Saved ${state.saveIds.size} items to SaveBox"
        else -> "Saved to SaveBox"
    }
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))

    val current = save ?: return
    Spacer(Modifier.height(10.dp))
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Thumbnail(current, Modifier.size(56.dp))
        Spacer(Modifier.width(12.dp))
        Text(current.displayTitle, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }

    if (state.saveIds.size == 1) {
        SectionLabel("Type")
        ChipRow(
            options = SaveType.entries,
            selected = { it == current.type },
            label = { it.label },
            onToggle = { type ->
                onTouch()
                scope.launch { deps.repository.setClassification(firstId, type, current.intent) }
            },
        )
        SectionLabel("Intent")
        ChipRow(
            options = SaveIntent.entries,
            selected = { it == current.intent },
            label = { it.label },
            onToggle = { intent ->
                onTouch()
                scope.launch { deps.repository.setClassification(firstId, current.type, intent) }
            },
        )
        OutlinedTextField(
            value = note,
            onValueChange = { onTouch(); note = it },
            placeholder = { Text("Add a note (optional)") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            singleLine = true,
        )
    }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        TextButton(onClick = { onOpenApp(firstId) }) { Text("Open SaveBox") }
        Button(onClick = {
            scope.launch {
                if (note.isNotBlank()) deps.repository.setNote(firstId, note)
                onClose()
            }
        }) { Text("Done") }
    }
}
