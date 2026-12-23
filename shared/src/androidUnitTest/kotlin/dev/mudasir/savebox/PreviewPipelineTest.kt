package dev.mudasir.savebox

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.mudasir.savebox.capture.CaptureService
import dev.mudasir.savebox.capture.LinkMetadataFetcher
import dev.mudasir.savebox.data.SaveRepository
import dev.mudasir.savebox.db.SaveBoxDatabase
import dev.mudasir.savebox.model.Save
import dev.mudasir.savebox.model.SourceApp
import dev.mudasir.savebox.tagging.RuleBasedTagger
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The preview pipeline against a fake web, since real Instagram/TikTok can't be reached in tests. */
class PreviewPipelineTest {

    private fun repo(): SaveRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        SaveBoxDatabase.Schema.create(driver)
        return SaveRepository(driver, Dispatchers.Unconfined)
    }

    private val html = headersOf(HttpHeaders.ContentType, "text/html")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun fakeWeb() = HttpClient(MockEngine { request ->
        val url = request.url.toString()
        when {
            // Instagram: the post page is a login wall without og:image…
            url.startsWith("https://www.instagram.com/reel/ABC123") ->
                respond("<html><head><title>Instagram</title></head><body>Log in</body></html>", headers = html)
            // …but the public embed page has the image.
            url.startsWith("https://www.instagram.com/p/ABC123/embed") ->
                respond("""<img class="EmbeddedMediaImage" src="https://cdn.instagram.test/abc.jpg">""", headers = html)
            url.startsWith("https://www.tiktok.com/oembed") ->
                respond(
                    """{"title":"Best karahi in town","author_name":"foodie","thumbnail_url":"https://cdn.tiktok.test/t.jpg"}""",
                    headers = json,
                )
            url.startsWith("https://www.youtube.com/oembed") -> respond("", HttpStatusCode.NotFound)
            else -> respond("", HttpStatusCode.NotFound)
        }
    })

    /** Background work (preview fetching) runs here; [settle] waits for all of it. */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private suspend fun settle() = background.coroutineContext.job.children.toList().joinAll()

    private fun service(repo: SaveRepository, scope: CoroutineScope, downloaded: MutableList<String>) =
        CaptureService(
            repo = repo,
            tagger = RuleBasedTagger(),
            fetcher = LinkMetadataFetcher(fakeWeb()),
            backgroundScope = scope,
            thumbnails = { url -> downloaded += url; "/thumbs/${downloaded.size}.jpg" },
        )

    @Test
    fun instagramReelGetsImageFromEmbedPageAndIsCachedLocally() = runBlocking {
        val repo = repo()
        val downloaded = mutableListOf<String>()
        val capture = service(repo, background, downloaded)
        val id = capture.captureText("https://www.instagram.com/reel/ABC123/?igsh=xyz")!!.saveId
        settle()

        val save = repo.getSave(id)!!
        assertEquals("https://cdn.instagram.test/abc.jpg", save.thumbnailUrl)
        assertEquals(listOf("https://cdn.instagram.test/abc.jpg"), downloaded)
        assertEquals("/thumbs/1.jpg", save.thumbnailPath)
        assertEquals("file:///thumbs/1.jpg", save.previewImage)
        assertTrue(save.isVideo)
        assertNull(save.title, "the login page's generic \"Instagram\" title must not be kept")
    }

    @Test
    fun tiktokUsesOembedTitleAuthorAndThumbnail() = runBlocking {
        val repo = repo()
        val downloaded = mutableListOf<String>()
        val id = service(repo, background, downloaded).captureText("https://www.tiktok.com/@foodie/video/123")!!.saveId
        settle()

        val save = repo.getSave(id)!!
        assertEquals("Best karahi in town", save.title)
        assertEquals("foodie", save.author)
        assertEquals("/thumbs/1.jpg", save.thumbnailPath)
    }

    @Test
    fun youtubeThumbnailShowsInstantlyEvenWhenTheFetchFails() = runBlocking {
        val repo = repo()
        val downloaded = mutableListOf<String>()
        val id = service(repo, background, downloaded).captureText("https://youtu.be/dQw4w9WgXcQ")!!.saveId
        // Before any background work runs:
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", repo.getSave(id)!!.thumbnailUrl)
        settle()
        assertEquals("/thumbs/1.jpg", repo.getSave(id)!!.thumbnailPath)
    }

    @Test
    fun refreshPreviewFillsAMissingImage() = runBlocking {
        val repo = repo()
        val downloaded = mutableListOf<String>()
        // First captured with no fetcher (as if offline).
        val offline = CaptureService(repo, RuleBasedTagger(), fetcher = null, backgroundScope = background)
        val id = offline.captureText("https://www.instagram.com/reel/ABC123/")!!.saveId
        assertNull(repo.getSave(id)!!.previewImage)

        service(repo, background, downloaded).refreshPreview(id)
        settle()
        assertEquals("/thumbs/1.jpg", repo.getSave(id)!!.thumbnailPath)
    }

    @Test
    fun videoFrameCapturesAreMarkedAsVideo() = runBlocking {
        val repo = repo()
        val capture = CaptureService(repo, RuleBasedTagger(), fetcher = null, backgroundScope = background)
        val id = capture.captureImage("/images/frame.jpg", ocrText = null, source = SourceApp.GALLERY, isVideoFrame = true).saveId
        val save = repo.getSave(id)!!
        assertTrue(Save.VIDEO_TAG in save.tags)
        assertTrue(save.isVideo)
    }

    @Test
    fun existingV1DatabaseMigratesWithoutLosingSaves() = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        // The v0.1 (schema 1) table, exactly as shipped.
        driver.execute(
            null,
            """CREATE TABLE SaveEntity (
                id INTEGER PRIMARY KEY AUTOINCREMENT, sourceApp TEXT NOT NULL, url TEXT, title TEXT, body TEXT,
                author TEXT, thumbnailUrl TEXT, localImagePath TEXT, ocrText TEXT, note TEXT, type TEXT NOT NULL,
                intent TEXT NOT NULL, status TEXT NOT NULL, keepForever INTEGER NOT NULL DEFAULT 0,
                userEdited INTEGER NOT NULL DEFAULT 0, remindAt INTEGER, createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL, lastTouchedAt INTEGER NOT NULL)""",
            0,
        )
        driver.execute(null, "CREATE TABLE TagEntity (saveId INTEGER NOT NULL, tag TEXT NOT NULL, PRIMARY KEY (saveId, tag))", 0)
        driver.execute(null, "CREATE TABLE SettingEntity (key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)", 0)
        driver.execute(
            null,
            """INSERT INTO SaveEntity(sourceApp, url, title, type, intent, status, createdAt, updatedAt, lastTouchedAt)
               VALUES ('TIKTOK', 'https://vm.tiktok.com/x', 'Old save', 'RECIPE', 'TRY', 'NEW', 1, 1, 1)""",
            0,
        )

        assertEquals(3L, SaveBoxDatabase.Schema.version)
        SaveBoxDatabase.Schema.migrate(driver, 1, SaveBoxDatabase.Schema.version)

        val repo = SaveRepository(driver, Dispatchers.Unconfined)
        val save = repo.getSave(1)!!
        assertEquals("Old save", save.title)
        assertEquals("https://vm.tiktok.com/x", save.url)
        assertNull(save.thumbnailPath)
        repo.setThumbnailPath(1, "/thumbs/a.jpg")
        assertEquals("/thumbs/a.jpg", repo.getSave(1)!!.thumbnailPath)
        assertEquals(1L, repo.getSave(1)!!.lastTouchedAt)
    }
}
