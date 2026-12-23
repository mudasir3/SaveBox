package dev.mudasir.savebox

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import dev.mudasir.savebox.ui.AppDependencies
import dev.mudasir.savebox.ui.ShareSheet
import dev.mudasir.savebox.ui.ShareState
import kotlinx.coroutines.launch

/** Receives Share → SaveBox from any app, saves immediately, and shows a small confirmation sheet. */
class ShareActivity : ComponentActivity() {

    private val state = mutableStateOf<ShareState>(ShareState.Working)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val deps = AppDependencies(container.repository, container.capture, AndroidPlatform(this), container.notes, container.mediaVault)
        setContent {
            ShareSheet(
                state = state.value,
                deps = deps,
                onClose = { finish() },
                onOpenApp = { id ->
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_SAVE_ID, id)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    )
                    finish()
                },
            )
        }

        // Only handle the share once, not again after a rotation.
        if (savedInstanceState == null) handleShare(intent) else finish()
    }

    private fun handleShare(intent: Intent) {
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
        val type = intent.type.orEmpty()

        lifecycleScope.launch {
            state.value = runCatching {
                when {
                    intent.action == Intent.ACTION_SEND && (type.startsWith("image/") || type.startsWith("video/")) -> {
                        val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                        saveImages(listOfNotNull(uri), text)
                    }
                    intent.action == Intent.ACTION_SEND_MULTIPLE -> {
                        val uris = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                        saveImages(uris, text)
                    }
                    else -> {
                        val result = container.capture.captureText(text, subject)
                        if (result == null) ShareState.Failed("Nothing to save in what was shared.")
                        else ShareState.Saved(listOf(result.saveId), result.duplicate)
                    }
                }
            }.getOrElse { ShareState.Failed("Couldn't save: ${it.message ?: "unknown error"}") }
        }
    }

    private suspend fun saveImages(uris: List<Uri>, text: String?): ShareState {
        if (uris.isEmpty()) return ShareState.Failed("No image or video found in what was shared.")
        val results = container.images.ingestAndSave(uris, container.capture, text)
        return if (results.isEmpty()) ShareState.Failed("Couldn't read what was shared.")
        else ShareState.Saved(results.map { it.saveId }, duplicate = false)
    }
}
