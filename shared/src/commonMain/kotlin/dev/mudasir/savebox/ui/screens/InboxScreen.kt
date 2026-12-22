package dev.mudasir.savebox.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.mudasir.savebox.model.Save
import dev.mudasir.savebox.model.SaveStatus
import dev.mudasir.savebox.ui.AppDependencies
import dev.mudasir.savebox.ui.components.EmptyState
import dev.mudasir.savebox.ui.components.SaveCard
import kotlinx.coroutines.launch

@Composable
fun InboxScreen(
    saves: List<Save>,
    deps: AppDependencies,
    onOpen: (Long) -> Unit,
    contentPadding: PaddingValues,
) {
    val inbox = saves.filter { it.status == SaveStatus.NEW }
    if (inbox.isEmpty()) {
        EmptyState(
            title = "Inbox zero",
            message = "Share any post to SaveBox from Instagram, TikTok, LinkedIn or Facebook, " +
                "or tap + to import screenshots. New saves land here.",
            modifier = Modifier.padding(contentPadding),
        )
        return
    }
    val scope = rememberCoroutineScope()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 88.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                "Swipe right when done, left to archive. Tap to open.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(inbox, key = { it.id }) { save ->
            SwipeableSave(
                save = save,
                onDone = { scope.launch { deps.repository.setStatus(save.id, SaveStatus.DONE) } },
                onArchive = { scope.launch { deps.repository.setStatus(save.id, SaveStatus.ARCHIVED) } },
                onOpen = { onOpen(save.id) },
            )
        }
    }
}

@Composable
fun SwipeableSave(save: Save, onDone: () -> Unit, onArchive: () -> Unit, onOpen: () -> Unit) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> { onDone(); true }
                SwipeToDismissBoxValue.EndToStart -> { onArchive(); true }
                SwipeToDismissBoxValue.Settled -> false
            }
        },
    )
    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            val toDone = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val color = if (toDone) Color(0xFF16A34A) else Color(0xFF6B7280)
            Box(
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(color).padding(horizontal = 20.dp),
                contentAlignment = if (toDone) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (toDone) Icons.Filled.Check else Icons.Filled.Delete, contentDescription = null, tint = Color.White)
                    Text(if (toDone) "  Done" else "  Archive", color = Color.White)
                }
            }
        },
    ) {
        SaveCard(save = save, onClick = onOpen)
    }
}
