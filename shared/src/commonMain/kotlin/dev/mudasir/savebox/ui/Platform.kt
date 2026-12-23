package dev.mudasir.savebox.ui

import androidx.compose.runtime.mutableStateListOf
import dev.mudasir.savebox.capture.CaptureService
import dev.mudasir.savebox.data.SaveRepository
import dev.mudasir.savebox.notes.MediaVault
import dev.mudasir.savebox.notes.NotesService

/** Things only the host OS can do. Android implements this in MainActivity; iOS can later. */
interface PlatformActions {
    fun openUrl(url: String)
    fun shareText(text: String)
    fun pickImages()
    /** Lets the user choose a photo or screenshot as this save's preview image. */
    fun pickCoverImage(saveId: Long)
    fun scheduleReminder(saveId: Long, atMillis: Long, title: String)
    fun cancelReminder(saveId: Long)

    /** Copies text; [sensitive] hides it from the clipboard preview (Android 13+) — for passwords. */
    fun copyToClipboard(text: String, sensitive: Boolean)

    /** Blocks screenshots and the recent-apps preview while protected notes are on screen. */
    fun setScreenSecure(secure: Boolean)

    /** Photo picker for encrypted media on protected note [noteId]. */
    fun pickVaultMedia(noteId: Long)
}

class AppDependencies(
    val repository: SaveRepository,
    val capture: CaptureService,
    val platform: PlatformActions,
    val notes: NotesService,
    val media: MediaVault,
)

sealed interface Screen {
    data object Inbox : Screen
    data object Library : Screen
    data object Review : Screen
    data object Settings : Screen
    data object Notes : Screen
    data class Detail(val saveId: Long) : Screen

    /** [noteId] null = new note; [protected] is the starting state of the toggle for a new note. */
    data class NoteEditor(val noteId: Long?, val protected: Boolean = false) : Screen

    /** Full-screen encrypted photo or video from a protected note. */
    data class VaultMedia(val noteId: Long, val attachmentId: String) : Screen
}

/** Minimal back stack; the Android back button calls [pop]. */
class Navigator(start: Screen = Screen.Inbox) {
    private val stack = mutableStateListOf(start)

    val current: Screen get() = stack.last()

    /** Switches tab: resets the stack to a single root screen. */
    fun selectTab(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }

    fun push(screen: Screen) {
        stack.add(screen)
    }

    /** Swaps the top screen (e.g. a new note becomes that note once saved). */
    fun replaceTop(screen: Screen) {
        stack[stack.lastIndex] = screen
    }

    /** Returns false when there is nothing to go back to. */
    fun pop(): Boolean {
        if (stack.size <= 1) {
            if (stack.firstOrNull() != Screen.Inbox) {
                selectTab(Screen.Inbox)
                return true
            }
            return false
        }
        stack.removeAt(stack.lastIndex)
        return true
    }
}
