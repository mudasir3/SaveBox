package dev.mudasir.savebox

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.mudasir.savebox.db.SaveBoxDatabase
import dev.mudasir.savebox.notes.NoteCipher
import dev.mudasir.savebox.notes.NoteRepository
import dev.mudasir.savebox.notes.NoteSaveResult
import dev.mudasir.savebox.notes.NotesService
import dev.mudasir.savebox.notes.UnlockResult
import dev.mudasir.savebox.notes.VaultAvailability
import dev.mudasir.savebox.notes.VaultException
import dev.mudasir.savebox.notes.VaultState
import dev.mudasir.savebox.ui.screens.filterNotes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Same blob format and failure modes as the Keystore cipher, with a software AES-GCM key and an
 * "auth window" the test opens and closes.
 */
private class TestCipher : NoteCipher {
    var screenLock = true
    var userApproves = true
    var authWindowOpen = false
    var keyLost = false
    var prompts = 0
    private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    override fun availability() = if (screenLock) VaultAvailability.READY else VaultAvailability.NO_SCREEN_LOCK

    override suspend fun authenticate(): Boolean {
        prompts++
        authWindowOpen = userApproves
        return userApproves
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        check()
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        return byteArrayOf(1) + iv + c.doFinal(plain)
    }

    override fun decrypt(blob: ByteArray): ByteArray {
        check()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob.copyOfRange(1, 13))) }
        return c.doFinal(blob, 13, blob.size - 13)
    }

    private fun check() {
        if (keyLost) throw VaultException.KeyLost()
        if (!authWindowOpen) throw VaultException.AuthRequired()
    }
}

class NotesTest {
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { SaveBoxDatabase.Schema.create(it) }
    private val repo = NoteRepository(driver, Dispatchers.Unconfined)
    private val cipher = TestCipher()
    private val notes = NotesService(repo, cipher)

    @Test
    fun plainNotesSaveEditPinAndDelete(): Unit = runBlocking {
        val id = (notes.save(null, " Groceries ", "milk\neggs\n", protected = false) as NoteSaveResult.Saved).id
        var all = notes.observeNotes().first()
        assertEquals("Groceries", all.single().title)
        assertEquals("milk\neggs", all.single().body)
        assertEquals(0, cipher.prompts) // plain notes never ask for a fingerprint

        notes.save(id, "Groceries", "milk", protected = false)
        notes.setPinned(id, true)
        all = notes.observeNotes().first()
        assertEquals("milk", all.single().body)
        assertTrue(all.single().pinned)

        assertEquals(NoteSaveResult.Empty, notes.save(null, "  ", "\n", protected = false))
        notes.delete(id)
        assertTrue(notes.observeNotes().first().isEmpty())
    }

    @Test
    fun protectedNoteIsStoredOnlyAsCiphertext(): Unit = runBlocking {
        val result = notes.save(null, "Bank login", "user: mudasir / pass: hunter2", protected = true)
        val id = (result as NoteSaveResult.Saved).id
        assertEquals(1, cipher.prompts) // vault was locked, so saving asked once

        val row = repo.get(id)!!
        assertTrue(row.isProtected)
        assertEquals("", row.title)
        assertEquals("", row.body)
        val stored = row.cipherText!!
        assertFalse(stored.contains("hunter2"))
        assertFalse(stored.contains("Bank"))

        // Unlocked right now: readable.
        assertEquals("user: mudasir / pass: hunter2", notes.observeNotes().first().single().body)
    }

    @Test
    fun lockingHidesContentAndUnlockingRestoresIt(): Unit = runBlocking {
        notes.save(null, "Wi-Fi", "router123", protected = true)
        notes.lock()
        cipher.authWindowOpen = false
        val locked = notes.observeNotes().first().single()
        assertTrue(locked.locked)
        assertEquals("", locked.title)
        assertEquals("", locked.body)
        assertTrue(filterNotes(listOf(locked), "wi").isEmpty()) // locked notes don't leak through search

        assertEquals(UnlockResult.UNLOCKED, notes.unlock())
        val open = notes.observeNotes().first().single()
        assertFalse(open.locked)
        assertEquals("Wi-Fi", open.title)
        assertEquals(listOf(open), filterNotes(listOf(open), "wi"))
    }

    @Test
    fun cancelledPromptSavesNothing(): Unit = runBlocking {
        cipher.userApproves = false
        val result = notes.save(null, "PIN", "1234", protected = true)
        assertEquals(NoteSaveResult.NotSaved(UnlockResult.CANCELLED), result)
        assertTrue(repo.snapshot().isEmpty())
        assertEquals(UnlockResult.CANCELLED, notes.unlock())
        assertIs<VaultState.Locked>(notes.vault.value)
    }

    @Test
    fun expiredAuthWindowAsksAgainOnSave(): Unit = runBlocking {
        notes.save(null, "a", "b", protected = true)
        cipher.authWindowOpen = false // 60 s passed, vault still unlocked in memory
        val prompts = cipher.prompts
        assertIs<NoteSaveResult.Saved>(notes.save(null, "c", "d", protected = true))
        assertEquals(prompts + 1, cipher.prompts)
    }

    @Test
    fun noScreenLockAndLostKeyAreReported(): Unit = runBlocking {
        cipher.screenLock = false
        assertEquals(UnlockResult.NO_SCREEN_LOCK, notes.unlock())
        assertEquals(NoteSaveResult.NotSaved(UnlockResult.NO_SCREEN_LOCK), notes.save(null, "x", "y", protected = true))

        cipher.screenLock = true
        notes.save(null, "x", "y", protected = true)
        notes.lock()
        cipher.keyLost = true
        assertEquals(UnlockResult.KEY_LOST, notes.unlock())
        assertEquals(VaultState.KeyLost, notes.vault.value)
    }

    @Test
    fun unprotectingWritesPlainTextAndForgetsCiphertext(): Unit = runBlocking {
        val id = (notes.save(null, "Old", "secret", protected = true) as NoteSaveResult.Saved).id
        notes.save(id, "Old", "not secret any more", protected = false)
        val row = repo.get(id)!!
        assertFalse(row.isProtected)
        assertNull(row.cipherText)
        assertEquals("not secret any more", row.body)
    }

    @Test
    fun v2DatabaseGainsNotesTable(): Unit = runBlocking {
        val old = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        SaveBoxDatabase.Schema.create(old)
        old.execute(null, "DROP TABLE NoteEntity", 0) // a v2 database had no notes table
        SaveBoxDatabase.Schema.migrate(old, 2, SaveBoxDatabase.Schema.version)
        val migrated = NoteRepository(old, Dispatchers.Unconfined)
        migrated.insertPlain("after upgrade", "")
        assertEquals("after upgrade", migrated.snapshot().single().title)
    }
}
