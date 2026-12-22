package dev.mudasir.savebox

import android.app.Application
import android.content.Context
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import dev.mudasir.savebox.capture.CaptureService
import dev.mudasir.savebox.capture.LinkMetadataFetcher
import dev.mudasir.savebox.data.SaveRepository
import dev.mudasir.savebox.db.SaveBoxDatabase
import dev.mudasir.savebox.tagging.RuleBasedTagger
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SaveBoxApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifications.createChannel(this)
        Workers.scheduleRecurring(this)
        // Clean up stale saves on every launch too, in case WorkManager was delayed.
        container.appScope.launch {
            container.repository.runExpiry(container.repository.expiryDays())
        }
    }
}

/** Manual dependency graph — small enough not to need a DI framework. */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val driver = AndroidSqliteDriver(SaveBoxDatabase.Schema, context, "savebox.db")
    val repository = SaveRepository(driver)

    private val httpClient = HttpClient(OkHttp)
    val capture = CaptureService(
        repo = repository,
        tagger = RuleBasedTagger(),
        fetcher = LinkMetadataFetcher(httpClient),
        backgroundScope = appScope,
        thumbnails = AndroidThumbnailStore(context, httpClient),
    )
    val images = ImageIngestor(context)
}

val Context.container: AppContainer
    get() = (applicationContext as SaveBoxApplication).container
