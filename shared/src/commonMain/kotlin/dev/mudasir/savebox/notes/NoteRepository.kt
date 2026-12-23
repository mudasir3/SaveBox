package dev.mudasir.savebox.notes

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.db.SqlDriver
import dev.mudasir.savebox.db.SaveBoxDatabase
import dev.mudasir.savebox.util.nowMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** A note row as stored. For protected notes [title]/[body] are empty and [cipherText] holds both. */
data class NoteRecord(
    val id: Long,
    val title: String,
    val body: String,
    val isProtected: Boolean,
    val cipherText: String?,
    val pinned: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Plain storage for notes; encryption happens in [NotesService] before anything reaches here. */
class NoteRepository(
    driver: SqlDriver,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = ::nowMillis,
) {
    private val q = SaveBoxDatabase(driver).noteQueries

    fun observe(): Flow<List<NoteRecord>> = q.selectAllNotes(::toRecord).asFlow().mapToList(dispatcher)

    suspend fun snapshot(): List<NoteRecord> = withContext(dispatcher) { q.selectAllNotes(::toRecord).executeAsList() }

    suspend fun get(id: Long): NoteRecord? = withContext(dispatcher) { q.selectNote(id, ::toRecord).executeAsOneOrNull() }

    suspend fun insertPlain(title: String, body: String): Long = insert(title, body, false, null)

    suspend fun insertProtected(cipherText: String): Long = insert("", "", true, cipherText)

    suspend fun updatePlain(id: Long, title: String, body: String) = withContext(dispatcher) {
        q.updateNote(title, body, 0, null, clock(), id)
    }

    suspend fun updateProtected(id: Long, cipherText: String) = withContext(dispatcher) {
        q.updateNote("", "", 1, cipherText, clock(), id)
    }

    suspend fun setPinned(id: Long, pinned: Boolean) = withContext(dispatcher) { q.setNotePinned(if (pinned) 1 else 0, id) }

    suspend fun delete(id: Long) = withContext(dispatcher) { q.deleteNote(id) }

    private suspend fun insert(title: String, body: String, isProtected: Boolean, cipherText: String?): Long =
        withContext(dispatcher) {
            val now = clock()
            q.transactionWithResult {
                q.insertNote(title, body, if (isProtected) 1 else 0, cipherText, now, now)
                q.lastNoteId().executeAsOne()
            }
        }

    @Suppress("LongParameterList")
    private fun toRecord(
        id: Long,
        title: String,
        body: String,
        isProtected: Long,
        cipherText: String?,
        pinned: Long,
        createdAt: Long,
        updatedAt: Long,
    ) = NoteRecord(id, title, body, isProtected != 0L, cipherText, pinned != 0L, createdAt, updatedAt)
}

