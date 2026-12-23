package dev.mudasir.savebox.ui.screens

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.mudasir.savebox.notes.Attachment
import dev.mudasir.savebox.notes.MediaKind
import dev.mudasir.savebox.ui.AppDependencies
import dev.mudasir.savebox.ui.VideoPlayer
import dev.mudasir.savebox.ui.components.PlayBadge
import dev.mudasir.savebox.ui.decodeImage
import kotlinx.coroutines.launch

/** "1:05" for a video length. */
fun formatDuration(ms: Long): String {
    val total = ms / 1000
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

/** Thumbnail grid of a protected note's encrypted photos/videos (decrypted into memory only). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VaultMediaGrid(attachments: List<Attachment>, deps: AppDependencies, onOpen: (Attachment) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        attachments.forEach { attachment ->
            val thumb by produceState<ImageBitmap?>(null, attachment.id) {
                value = deps.media.thumbnail(attachment)?.let { decodeImage(it, 320) }
            }
            Box(
                Modifier
                    .size(104.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onOpen(attachment) },
                contentAlignment = Alignment.Center,
            ) {
                thumb?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                if (attachment.kind == MediaKind.VIDEO) {
                    PlayBadge(size = 30)
                    attachment.durationMs?.let {
                        Text(
                            formatDuration(it),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** One encrypted photo (decoded in memory) or video (decrypted to a temp file deleted on close/lock). */
@Composable
fun VaultMediaScreen(
    noteId: Long,
    attachmentId: String,
    deps: AppDependencies,
    onDone: () -> Unit,
    contentPadding: PaddingValues,
) {
    val attachments by remember(noteId) { deps.media.observe(noteId) }.collectAsState(initial = null)
    val open by deps.media.isOpen.collectAsState()
    val attachment = attachments?.firstOrNull { it.id == attachmentId }
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }

    // Locked (left the app) or deleted: close instead of keeping anything on screen.
    LaunchedEffect(open, attachments) {
        if (!open || (attachments != null && attachment == null)) onDone()
    }
    if (attachment == null) return

    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (attachment.kind) {
                MediaKind.IMAGE -> {
                    val image by produceState<ImageBitmap?>(null, attachment.id) {
                        value = deps.media.image(attachment)?.let { decodeImage(it, 2048) }
                    }
                    image?.let { Image(it, contentDescription = "Protected photo", modifier = Modifier.fillMaxSize()) }
                        ?: CircularProgressIndicator()
                }
                MediaKind.VIDEO -> {
                    val path by produceState<String?>(null, attachment.id) { value = deps.media.preparePlayback(attachment) }
                    DisposableEffect(attachment.id) { onDispose { deps.media.releasePlayback() } }
                    path?.let { VideoPlayer(it, Modifier.fillMaxWidth().aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)) }
                        ?: CircularProgressIndicator()
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) {
            OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(if (attachment.kind == MediaKind.VIDEO) "Delete this video?" else "Delete this photo?") },
            text = { Text("The encrypted copy is deleted for good. The original in your gallery (if you kept it) isn't touched.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        deps.media.delete(attachment)
                        onDone()
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
