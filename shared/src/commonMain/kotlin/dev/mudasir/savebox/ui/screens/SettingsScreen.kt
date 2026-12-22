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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mudasir.savebox.model.Save
import dev.mudasir.savebox.model.SaveStatus
import dev.mudasir.savebox.ui.AppDependencies
import dev.mudasir.savebox.ui.components.ChipRow
import dev.mudasir.savebox.ui.components.SectionLabel
import dev.mudasir.savebox.util.DAY_MS
import dev.mudasir.savebox.util.nowMillis
import kotlinx.coroutines.launch

private val expiryOptions = listOf(30, 60, 90, 180, 0)

@Composable
fun SettingsScreen(saves: List<Save>, deps: AppDependencies, contentPadding: PaddingValues) {
    val scope = rememberCoroutineScope()
    var expiryDays by remember { mutableStateOf<Int?>(null) }
    var expiryMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { expiryDays = deps.repository.expiryDays() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
    ) {
        StatsCard(saves)

        SectionLabel("Auto-archive saves untouched for")
        val selected = expiryDays
        if (selected != null) {
            ChipRow(
                options = expiryOptions,
                selected = { it == selected },
                label = { if (it == 0) "Never" else "$it days" },
                onToggle = { days ->
                    expiryDays = days
                    scope.launch { deps.repository.setExpiryDays(days) }
                },
            )
        }
        Text(
            "Opening, editing or keeping a save resets its clock. Saves marked \"Keep forever\" never expire.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        OutlinedButton(
            onClick = {
                scope.launch {
                    val count = deps.repository.runExpiry(deps.repository.expiryDays())
                    expiryMessage = if (count == 0L) "Nothing to archive right now." else "Archived $count stale saves."
                }
            },
            modifier = Modifier.padding(horizontal = 16.dp),
        ) { Text("Run clean-up now") }
        expiryMessage?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }

        SectionLabel("Capture")
        Text(
            "• In Instagram, TikTok, LinkedIn, Facebook or YouTube: tap Share → SaveBox.\n" +
                "• Screenshots and photos: tap + → Import photos.\n" +
                "• Links or notes: tap + and paste.\n" +
                "• Weekly review reminder: Sundays at 11 AM.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        SectionLabel("About")
        Text(
            "SaveBox 0.1 · personal build. Everything is stored on this device only.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun StatsCard(saves: List<Save>) {
    val now = nowMillis()
    val recent = saves.filter { now - it.createdAt <= 30 * DAY_MS }
    val closedRecent = recent.count { !it.status.isOpen }
    val closureRate = if (recent.isEmpty()) null else (closedRecent * 100 / recent.size)

    Card(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("Your pile", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("New", saves.count { it.status == SaveStatus.NEW })
                Stat("Active", saves.count { it.status == SaveStatus.ACTIVE })
                Stat("Done", saves.count { it.status == SaveStatus.DONE })
                Stat("Archived", saves.count { it.status == SaveStatus.ARCHIVED })
            }
            Spacer(Modifier.height(12.dp))
            Text(
                if (closureRate == null) "Closure rate: save something to start tracking."
                else "Closure rate (last 30 days): $closureRate% of ${recent.size} saves finished or cleared",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: Int) {
    Column {
        Text(value.toString(), style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
