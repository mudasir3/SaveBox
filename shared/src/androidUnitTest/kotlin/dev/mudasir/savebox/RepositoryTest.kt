package dev.mudasir.savebox

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.mudasir.savebox.capture.CaptureService
import dev.mudasir.savebox.data.SaveRepository
import dev.mudasir.savebox.db.SaveBoxDatabase
import dev.mudasir.savebox.model.SaveIntent
import dev.mudasir.savebox.model.SaveStatus
import dev.mudasir.savebox.model.SaveType
import dev.mudasir.savebox.model.SourceApp
import dev.mudasir.savebox.tagging.RuleBasedTagger
import dev.mudasir.savebox.util.DAY_MS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RepositoryTest {
    private var now = 1_700_000_000_000L

    private fun newRepo(): SaveRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        SaveBoxDatabase.Schema.create(driver)
        return SaveRepository(driver, Dispatchers.Unconfined) { now }
    }

    private fun capture(repo: SaveRepository) =
        CaptureService(repo, RuleBasedTagger(), fetcher = null, backgroundScope = TestScope())

    @Test
    fun sharedLinkBecomesATaggedNewSave() = runTest {
        val repo = newRepo()
        val result = capture(repo).captureText(
            "Easy karahi recipe, ingredients in caption #food https://vm.tiktok.com/ZM123/",
        )!!
        val save = repo.getSave(result.saveId)!!
        assertEquals(SourceApp.TIKTOK, save.sourceApp)
        assertEquals("https://vm.tiktok.com/ZM123/", save.url)
        assertEquals(SaveType.RECIPE, save.type)
        assertEquals(SaveIntent.TRY, save.intent)
        assertEquals(SaveStatus.NEW, save.status)
        assertTrue("food" in save.tags)
    }

    @Test
    fun sharingTheSameLinkTwiceDoesNotDuplicate() = runTest {
        val repo = newRepo()
        val capture = capture(repo)
        val first = capture.captureText("https://www.instagram.com/reel/abc/")!!
        repo.setStatus(first.saveId, SaveStatus.ARCHIVED)
        val second = capture.captureText("look again https://www.instagram.com/reel/abc/")!!
        assertTrue(second.duplicate)
        assertEquals(first.saveId, second.saveId)
        assertEquals(SaveStatus.ACTIVE, repo.getSave(first.saveId)!!.status)
        assertEquals(1, repo.observeSaves().first().size)
    }

    @Test
    fun expiryArchivesOnlyUntouchedOpenSaves() = runTest {
        val repo = newRepo()
        val capture = capture(repo)
        val old = capture.captureText("old note")!!.saveId
        val kept = capture.captureText("keep this forever")!!.saveId
        repo.setKeepForever(kept, true)
        val done = capture.captureText("already done")!!.saveId
        repo.setStatus(done, SaveStatus.DONE)

        now += 91 * DAY_MS
        val fresh = capture.captureText("fresh note")!!.saveId

        assertEquals(1L, repo.runExpiry(90))
        assertEquals(SaveStatus.ARCHIVED, repo.getSave(old)!!.status)
        assertEquals(SaveStatus.NEW, repo.getSave(kept)!!.status)
        assertEquals(SaveStatus.DONE, repo.getSave(done)!!.status)
        assertEquals(SaveStatus.NEW, repo.getSave(fresh)!!.status)
        assertEquals(0L, repo.runExpiry(0))
    }

    @Test
    fun userClassificationWinsOverLaterAutoTagging() = runTest {
        val repo = newRepo()
        val id = capture(repo).captureText("random link https://example.com/post")!!.saveId
        repo.setClassification(id, SaveType.IDEA, SaveIntent.INSPIRATION)
        repo.applyAutoClassification(id, SaveType.ARTICLE, SaveIntent.READ, listOf("extra"))
        val save = repo.getSave(id)!!
        assertEquals(SaveType.IDEA, save.type)
        assertEquals(SaveIntent.INSPIRATION, save.intent)
        assertTrue("extra" in save.tags)
    }

    @Test
    fun reviewCandidatesAreOldestOpenFirstAndExcludeKeepForever() = runTest {
        val repo = newRepo()
        val capture = capture(repo)
        val a = capture.captureText("first")!!.saveId
        now += 1000
        val b = capture.captureText("second")!!.saveId
        now += 1000
        val c = capture.captureText("third")!!.saveId
        repo.setKeepForever(a, true)
        repo.setStatus(c, SaveStatus.DONE)
        assertEquals(listOf(b), repo.reviewCandidates(10).map { it.id })
    }

    @Test
    fun tagsAndNotesAndDelete() = runTest {
        val repo = newRepo()
        val id = capture(repo).captureText("note")!!.saveId
        repo.setTags(id, listOf(" Kotlin ", "#Career", "kotlin", ""))
        repo.setNote(id, "for the interview")
        val save = repo.getSave(id)
        assertNotNull(save)
        assertEquals(listOf("career", "kotlin"), save.tags)
        assertEquals("for the interview", save.note)
        repo.delete(id)
        assertFalse(repo.observeSaves().first().any { it.id == id })
    }
}
