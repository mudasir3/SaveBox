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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mudasir.savebox.model.Save
import dev.mudasir.savebox.model.SaveStatus
import dev.mudasir.savebox.ui.AppDependencies
import dev.mudasir.savebox.ui.components.EmptyState
import dev.mudasir.savebox.ui.components.Thumbnail
import dev.mudasir.savebox.util.relativeTime
import kotlinx.coroutines.launch

private const val REVIEW_BATCH = 10

/** Weekly review: the oldest untouched saves, one at a time — done, keep or archive. */
@Composable
fun ReviewScreen(deps: AppDependencies, onOpen: (Long) -> Unit, contentPadding: PaddingValues) {
    val scope = rememberCoroutineScope()
    var batch by remember { mutableStateOf<List<Save>?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var done by remember { mutableIntStateOf(0) }
    var kept by remember { mutableIntStateOf(0) }
    var archived by remember { mutableIntStateOf(0) }
    var round by remember { mutableIntStateOf(0) }

    LaunchedEffect(round) {
        batch = deps.repository.reviewCandidates(REVIEW_BATCH)
        index = 0
        done = 0; kept = 0; archived = 0
    }

    val items = batch ?: return
    Column(
        Modifier.fillMaxSize().padding(
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 16.dp,
            start = 16.dp,
            end = 16.dp,
        ),
    ) {
        if (items.isEmpty()) {
            EmptyState("Nothing to review", "Your open saves are all fresh. Come back next week.")
            return@Column
        }
        if (index >= items.size) {
            ReviewSummary(done, kept, archived, onAgain = { round++ })
            return@Column
        }

        val save = items[index]
        Text("${index + 1} of ${items.size} · oldest first", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(progress = { index.toFloat() / items.size }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth().weight(1f),
            shape = RoundedCornerShape(20.dp),
            onClick = { onOpen(save.id) },
        ) {
            Column(Modifier.padding(16.dp)) {
                Thumbnail(save, Modifier.fillMaxWidth().height(220.dp))
                Spacer(Modifier.height(12.dp))
                Text(save.displayTitle, style = MaterialTheme.typography.titleMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(
                    "${save.sourceApp.label} · ${save.type.label} · ${save.intent.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Saved ${relativeTime(save.createdAt)} · last touched ${relativeTime(save.lastTouchedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text("Tap the card to open it.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    scope.launch { deps.repository.setStatus(save.id, SaveStatus.ARCHIVED) }
                    archived++; index++
                },
                modifier = Modifier.weight(1f),
            ) { Text("Archive") }
            OutlinedButton(
                onClick = {
                    scope.launch { deps.repository.keep(save.id) }
                    kept++; index++
                },
                modifier = Modifier.weight(1f),
            ) { Text("Keep") }
            Button(
                onClick = {
                    scope.launch { deps.repository.setStatus(save.id, SaveStatus.DONE) }
                    done++; index++
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
            ) { Text("Done") }
        }
    }
}

@Composable
private fun ReviewSummary(done: Int, kept: Int, archived: Int, onAgain: () -> Unit) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Review complete", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Text("$done done · $archived archived · $kept kept", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(4.dp))
        Text(
            "${done + archived} saves cleared from your pile.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(20.dp))
        TextButton(onClick = onAgain) { Text("Review 10 more") }
    }
}
