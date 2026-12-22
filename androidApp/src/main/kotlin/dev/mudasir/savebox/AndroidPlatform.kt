package dev.mudasir.savebox

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import dev.mudasir.savebox.ui.PlatformActions

class AndroidPlatform(
    private val context: Context,
    private val onPickImages: () -> Unit = {},
    private val onPickCover: (Long) -> Unit = {},
) : PlatformActions {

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
}
