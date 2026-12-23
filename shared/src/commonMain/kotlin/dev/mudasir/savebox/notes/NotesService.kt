package dev.mudasir.savebox.notes

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** What the UI shows for a note. Protected notes are [locked] (no title/body) until the vault is unlocked. */
data class Note(
    val id: Long,
    val title: String,
    val body: String,
    val isProtected: Boolean,
    val pinned: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val locked: Boolean,
)

sealed interface VaultState {
    data object Locked : VaultState

    /** Decrypted protected notes, held in memory only while unlocked. */
    data class Unlocked(val contents: Map<Long, NoteContent>) : VaultState

    /** The Keystore key is gone (screen lock removed); protected notes can never be decrypted. */
    data object KeyLost : VaultState
}

@Serializable
data class NoteContent(val title: String, val body: String)

enum class UnlockResult { UNLOCKED, CANCELLED, NO_SCREEN_LOCK, KEY_LOST }

sealed interface NoteSaveResult {
    data class Saved(val id: Long) : NoteSaveResult

    /** Nothing to save (empty title and body). */
    data object Empty : NoteSaveResult

    /** Turning protection off isn't allowed while the note still has encrypted photos/videos. */
    data object HasEncryptedMedia : NoteSaveResult
    data class NotSaved(val reason: UnlockResult) : NoteSaveResult
}

/**
 * Notes + the protected-notes vault. Protected content is encrypted with [NoteCipher] before it is
 * stored and decrypted only into memory after the user authenticates; [lock] forgets it.
 */
@OptIn(ExperimentalEncodingApi::class)
class NotesService(
    private val repository: NoteRepository,
    private val cipher: NoteCipher,
    /** Other encrypted stores (media) that open with the vault. */
    private val hooks: List<VaultKeyHook> = emptyList(),
) {
    private val _vault = MutableStateFlow<VaultState>(VaultState.Locked)
    val vault: StateFlow<VaultState> = _vault.asStateFlow()

    private val mutex = Mutex()

    /** True while the system auth prompt is up, so leaving the app for it doesn't re-lock the vault. */
    var isAuthenticating: Boolean = false
        private set

    fun availability(): VaultAvailability = cipher.availability()

    fun observeNotes(): Flow<List<Note>> = combine(repository.observe(), vault) { records, state ->
        val contents = (state as? VaultState.Unlocked)?.contents.orEmpty()
        records.map { r ->
            val open = if (r.isProtected) contents[r.id] else NoteContent(r.title, r.body)
            Note(
                id = r.id,
                title = open?.title.orEmpty(),
                body = open?.body.orEmpty(),
                isProtected = r.isProtected,
                pinned = r.pinned,
                createdAt = r.createdAt,
                updatedAt = r.updatedAt,
                locked = r.isProtected && open == null,
            )
        }
    }

    /** Prompts for fingerprint/face/PIN, then decrypts every protected note into memory. */
    suspend fun unlock(): UnlockResult = mutex.withLock { unlockLocked() }

    /** Forget decrypted content (app went to the background, or the user tapped Lock). */
    fun lock() {
        hooks.forEach { it.onLock() }
        if (_vault.value is VaultState.Unlocked) _vault.value = VaultState.Locked
    }

    /**
     * Creates ([id] = null) or updates a note. Protected notes are encrypted first; if the vault is
     * locked, the user is asked to unlock it.
     */
    suspend fun save(id: Long?, title: String, body: String, protected: Boolean): NoteSaveResult = mutex.withLock {
        val content = NoteContent(title.trim(), body.trimEnd())
        if (content.title.isEmpty() && content.body.isBlank()) return NoteSaveResult.Empty
        if (!protected) {
            if (id != null && hooks.any { it.hasContent(id) }) return NoteSaveResult.HasEncryptedMedia
            val saved = if (id == null) {
                repository.insertPlain(content.title, content.body)
            } else {
                repository.updatePlain(id, content.title, content.body)
                id
            }
            // A note that just stopped being protected no longer needs its decrypted copy.
            (_vault.value as? VaultState.Unlocked)?.let { _vault.value = it.copy(contents = it.contents - saved) }
            return NoteSaveResult.Saved(saved)
        }
        if (_vault.value !is VaultState.Unlocked) {
            val result = unlockLocked()
            if (result != UnlockResult.UNLOCKED) return NoteSaveResult.NotSaved(result)
        }
        val blob = when (val sealed = encryptWithRetry(content)) {
            null -> return NoteSaveResult.NotSaved(UnlockResult.CANCELLED)
            else -> sealed
        }
        val saved = if (id == null) {
            repository.insertProtected(blob)
        } else {
            repository.updateProtected(id, blob)
            id
        }
        (_vault.value as? VaultState.Unlocked)?.let { _vault.value = it.copy(contents = it.contents + (saved to content)) }
        return NoteSaveResult.Saved(saved)
    }

    suspend fun delete(id: Long) = mutex.withLock {
        hooks.forEach { it.onNoteDeleted(id) }
        repository.delete(id)
        (_vault.value as? VaultState.Unlocked)?.let { _vault.value = it.copy(contents = it.contents - id) }
    }

    suspend fun setPinned(id: Long, pinned: Boolean) = repository.setPinned(id, pinned)

    private suspend fun unlockLocked(): UnlockResult {
        if (cipher.availability() == VaultAvailability.NO_SCREEN_LOCK) return UnlockResult.NO_SCREEN_LOCK
        if (!authenticate()) return UnlockResult.CANCELLED
        return try {
            val contents = repository.snapshot()
                .filter { it.isProtected && it.cipherText != null }
                .mapNotNull { record ->
                    // A single damaged note stays locked instead of blocking the others.
                    try {
                        record.id to decode(cipher.decrypt(Base64.decode(record.cipherText!!)))
                    } catch (_: VaultException.Corrupt) {
                        null
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                }
                .toMap()
            // Media keys must open now, while the Keystore's auth window is still open.
            hooks.forEach { it.onUnlock(cipher) }
            _vault.value = VaultState.Unlocked(contents)
            UnlockResult.UNLOCKED
        } catch (_: VaultException.KeyLost) {
            _vault.value = VaultState.KeyLost
            UnlockResult.KEY_LOST
        } catch (_: VaultException.AuthRequired) {
            // Auth passed but the key still refused (e.g. a weak biometric on an older Android).
            UnlockResult.CANCELLED
        }
    }

    /** Encrypts; if the Keystore's short auth window has passed, asks once more and retries. */
    private suspend fun encryptWithRetry(content: NoteContent): String? {
        val plain = Json.encodeToString(NoteContent.serializer(), content).encodeToByteArray()
        return try {
            Base64.encode(cipher.encrypt(plain))
        } catch (_: VaultException.AuthRequired) {
            if (!authenticate()) return null
            try {
                Base64.encode(cipher.encrypt(plain))
            } catch (_: VaultException) {
                null
            }
        } catch (_: VaultException.KeyLost) {
            _vault.value = VaultState.KeyLost
            null
        }
    }

    private suspend fun authenticate(): Boolean {
        isAuthenticating = true
        return try {
            cipher.authenticate()
        } finally {
            isAuthenticating = false
        }
    }

    private fun decode(bytes: ByteArray): NoteContent = try {
        Json.decodeFromString(NoteContent.serializer(), bytes.decodeToString())
    } catch (_: IllegalArgumentException) {
        throw VaultException.Corrupt()
    }
}
