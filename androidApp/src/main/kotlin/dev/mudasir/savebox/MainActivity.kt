package dev.mudasir.savebox

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import java.lang.ref.WeakReference
import dev.mudasir.savebox.notes.ImportResult
import dev.mudasir.savebox.ui.AppDependencies
import dev.mudasir.savebox.ui.Navigator
import dev.mudasir.savebox.ui.SaveBoxApp
import dev.mudasir.savebox.ui.Screen
import kotlinx.coroutines.launch

/** FragmentActivity (still a ComponentActivity) because the biometric prompt needs one. */
class MainActivity : FragmentActivity() {

    private val navigator = Navigator()

    private val pickImages = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_IMAGES)) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        Toast.makeText(this, "Reading ${uris.size} item(s)…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val results = container.images.ingestAndSave(uris, container.capture)
            Toast.makeText(this@MainActivity, "Imported ${results.size} of ${uris.size}", Toast.LENGTH_SHORT).show()
        }
    }

    /** Which save the cover picker was opened for. */
    private var coverForSaveId: Long? = null

    private val pickCover = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val saveId = coverForSaveId ?: return@registerForActivityResult
        coverForSaveId = null
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val path = container.images.ingestCover(uri)
            if (path != null) container.repository.setThumbnailPath(saveId, path)
            else Toast.makeText(this@MainActivity, "Couldn't use that image", Toast.LENGTH_SHORT).show()
        }
    }

    /** Which protected note the vault picker was opened for; while set, leaving for the picker doesn't lock. */
    private var vaultPickForNote: Long? = null

    private val pickVaultMedia = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_VAULT_ITEMS)) { uris ->
        val noteId = vaultPickForNote ?: return@registerForActivityResult
        vaultPickForNote = null
        if (uris.isEmpty()) return@registerForActivityResult
        Toast.makeText(this, "Encrypting ${uris.size} item(s)…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val message = when (val result = container.mediaVault.import(noteId, uris)) {
                ImportResult.Locked -> "Vault locked — unlock and try again"
                is ImportResult.Imported -> buildString {
                    append("Encrypted ${result.count}")
                    if (result.failed > 0) append(", ${result.failed} failed")
                    append(". Originals are still in your gallery.")
                }
            }
            Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
        }
    }

    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val deps = AppDependencies(
            repository = container.repository,
            capture = container.capture,
            platform = AndroidPlatform(
                context = this,
                onPickImages = {
                    pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                },
                onPickCover = { saveId ->
                    coverForSaveId = saveId
                    pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                window = { window },
                onPickVaultMedia = { noteId ->
                    vaultPickForNote = noteId
                    pickVaultMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                },
            ),
            notes = container.notes,
            media = container.mediaVault,
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!navigator.pop()) finish()
            }
        })

        handleIntent(intent)
        askForNotificationsOnce()

        setContent { SaveBoxApp(deps, navigator) }
    }

    override fun onStart() {
        super.onStart()
        container.foregroundActivity = WeakReference(this)
    }

    override fun onStop() {
        super.onStop()
        // Leaving the app re-locks protected notes — except while the PIN/fingerprint screen itself is up.
        if (!container.notes.isAuthenticating && vaultPickForNote == null) container.notes.lock()
        if (container.foregroundActivity?.get() === this) container.foregroundActivity = null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val saveId = intent.getLongExtra(EXTRA_SAVE_ID, -1L)
        when {
            saveId >= 0 -> {
                navigator.selectTab(Screen.Inbox)
                navigator.push(Screen.Detail(saveId))
            }
            intent.getBooleanExtra(EXTRA_OPEN_REVIEW, false) -> navigator.selectTab(Screen.Review)
        }
        intent.removeExtra(EXTRA_SAVE_ID)
        intent.removeExtra(EXTRA_OPEN_REVIEW)
    }

    private fun askForNotificationsOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        val prefs = getSharedPreferences("savebox", MODE_PRIVATE)
        if (prefs.getBoolean("asked_notifications", false)) return
        prefs.edit().putBoolean("asked_notifications", true).apply()
        requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    companion object {
        const val EXTRA_SAVE_ID = "dev.mudasir.savebox.SAVE_ID"
        const val EXTRA_OPEN_REVIEW = "dev.mudasir.savebox.OPEN_REVIEW"
        private const val MAX_IMAGES = 30
        private const val MAX_VAULT_ITEMS = 20
    }
}
