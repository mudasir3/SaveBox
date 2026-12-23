package dev.mudasir.savebox.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap

/** Decodes decrypted image bytes in memory, downsampled so neither side exceeds [maxPx]. */
expect fun decodeImage(bytes: ByteArray, maxPx: Int): ImageBitmap?

/** Plays a (temporary, decrypted) local video file with basic controls. */
@Composable
expect fun VideoPlayer(path: String, modifier: Modifier = Modifier)
