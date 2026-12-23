package dev.mudasir.savebox.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.viewinterop.AndroidView
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream

actual fun decodeImage(bytes: ByteArray, maxPx: Int): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: return null
    val degrees = runCatching { ExifInterface(ByteArrayInputStream(bytes)).rotationDegrees }.getOrDefault(0)
    val upright = if (degrees == 0) {
        bitmap
    } else {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
    }
    return upright.asImageBitmap()
}

@Composable
actual fun VideoPlayer(path: String, modifier: Modifier) {
    var view: VideoView? = null
    AndroidView(
        modifier = modifier,
        factory = { context ->
            VideoView(context).also { v ->
                view = v
                val controls = MediaController(context).apply { setAnchorView(v) }
                v.setMediaController(controls)
                v.setVideoPath(path)
                v.setOnPreparedListener { it.isLooping = false; v.start() }
            }
        },
    )
    DisposableEffect(path) { onDispose { view?.stopPlayback() } }
}
