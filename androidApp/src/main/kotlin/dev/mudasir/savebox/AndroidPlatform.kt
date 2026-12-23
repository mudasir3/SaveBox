package dev.mudasir.savebox

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import dev.mudasir.savebox.ui.PlatformActions

class AndroidPlatform(
    private val context: Context,
    private val onPickImages: () -> Unit = {},
    private val onPickCover: (Long) -> Unit = {},
    private val window: () -> Window? = { null },
    private val onPickVaultMedia: (Long) -> Unit = {},
) : PlatformActions {

    override fun pickVaultMedia(noteId: Long) = onPickVaultMedia(noteId)


    override fun openUrl(url: String) {
        // Opens in the Instagram/TikTok/LinkedIn app when installed, otherwise the browser.
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No app can open this link", Toast.LENGTH_SHORT).show()
        }
    }

    override fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun pickImages() = onPickImages()

    override fun pickCoverImage(saveId: Long) = onPickCover(saveId)

    override fun scheduleReminder(saveId: Long, atMillis: Long, title: String) {
        Workers.scheduleReminder(context, saveId, atMillis, title)
    }

    override fun cancelReminder(saveId: Long) {
        Workers.cancelReminder(context, saveId)
    }

    override fun copyToClipboard(text: String, sensitive: Boolean) {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(if (sensitive) "Protected note" else "Note", text)
        if (sensitive) {
            // Keeps the value out of the Android 13+ clipboard preview and keyboard suggestions.
            clip.description.extras = PersistableBundle().apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                } else {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
            }
        }
        clipboard.setPrimaryClip(clip)
        // Android 13+ shows its own "copied" confirmation.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }

    override fun setScreenSecure(secure: Boolean) {
        val w = window() ?: return
        if (secure) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
