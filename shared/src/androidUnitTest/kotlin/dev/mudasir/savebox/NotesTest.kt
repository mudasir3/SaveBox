package dev.mudasir.savebox

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.mudasir.savebox.db.SaveBoxDatabase
import dev.mudasir.savebox.notes.AttachmentRepository
import dev.mudasir.savebox.notes.MediaKind
import dev.mudasir.savebox.notes.NoteCipher
import dev.mudasir.savebox.notes.NoteRepository
import dev.mudasir.savebox.notes.NoteSaveResult
import dev.mudasir.savebox.notes.NotesService
import dev.mudasir.savebox.notes.UnlockResult
import dev.mudasir.savebox.notes.VaultAvailability
import dev.mudasir.savebox.notes.VaultException
import dev.mudasir.savebox.notes.VaultKeyHook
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

/** Stands in for the media vault: records hook calls and wraps a key with the real cipher. */
private class RecordingHook(private val attachments: AttachmentRepository) : VaultKeyHook {
    var wrappedKey: ByteArray? = null
    var openKey: ByteArray? = null
    var locks = 0

    override suspend fun onUnlock(cipher: NoteCipher) {
        val wrapped = wrappedKey
        openKey = if (wrapped == null) {
            ByteArray(32) { it.toByte() }.also { wrappedKey = cipher.encrypt(it) }
        } else {
            cipher.decrypt(wrapped)
        }
    }

    override fun onLock() {
        openKey = null
        locks++
    }

    override suspend fun onNoteDeleted(noteId: Long) = attachments.deleteForNote(noteId)

    override suspend fun hasContent(noteId: Long) = attachments.forNote(noteId).isNotEmpty()
}

class NotesTest {
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { SaveBoxDatabase.Schema.create(it) }
    private val repo = NoteRepository(driver, Dispatchers.Unconfined)
    private val attachments = AttachmentRepository(driver, Dispatchers.Unconfined)
    private val cipher = TestCipher()
    private val hook = RecordingHook(attachments)
    private val notes = NotesService(repo, cipher, listOf(hook))

    @Test
    fun mediaKeyOpensWithUnlockAndClosesWithLock(): Unit = runBlocking {
        assertEquals(UnlockResult.UNLOCKED, notes.unlock())
        val key = hook.openKey!!
        assertFalse(hook.wrappedKey!!.contentEquals(key)) // stored wrapped, never in clear
        notes.lock()
        assertNull(hook.openKey)
        cipher.authWindowOpen = false
        notes.unlock()
        assertTrue(key.contentEquals(hook.openKey!!)) // same media key after unwrapping
    }

    @Test
    fun noteWithEncryptedMediaCantBeUnprotectedAndDeletingRemovesMedia(): Unit = runBlocking {
        val id = (notes.save(null, "IDs", "", protected = true) as NoteSaveResult.Saved).id
        attachments.insert("a1", id, MediaKind.IMAGE, 1234, null)
        attachments.insert("a2", id, MediaKind.VIDEO, 9999, 65_000)
        assertEquals(mapOf(id to 2L), attachments.observeCounts().first())

        assertEquals(NoteSaveResult.HasEncryptedMedia, notes.save(id, "IDs", "", protected = false))
        assertTrue(repo.get(id)!!.isProtected)

        notes.delete(id)
        assertTrue(attachments.forNote(id).isEmpty())
        assertTrue(attachments.allIds().isEmpty())
    }

    @Test
    fun v3DatabaseGainsAttachmentsTable(): Unit = runBlocking {
        val old = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        SaveBoxDatabase.Schema.create(old)
        old.execute(null, "DROP INDEX attachment_note", 0)
        old.execute(null, "DROP TABLE AttachmentEntity", 0)
        SaveBoxDatabase.Schema.migrate(old, 3, SaveBoxDatabase.Schema.version)
        val migrated = AttachmentRepository(old, Dispatchers.Unconfined)
        migrated.insert("x", 1, MediaKind.IMAGE, 1, null)
        assertEquals(setOf("x"), migrated.allIds())
    }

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
        // A v2 database had neither notes nor attachments.
        old.execute(null, "DROP TABLE NoteEntity", 0)
        old.execute(null, "DROP INDEX attachment_note", 0)
        old.execute(null, "DROP TABLE AttachmentEntity", 0)
        SaveBoxDatabase.Schema.migrate(old, 2, SaveBoxDatabase.Schema.version)
        val migrated = NoteRepository(old, Dispatchers.Unconfined)
        migrated.insertPlain("after upgrade", "")
        assertEquals("after upgrade", migrated.snapshot().single().title)
    }
}
