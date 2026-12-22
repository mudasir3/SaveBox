package dev.mudasir.savebox.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.db.SqlDriver
import dev.mudasir.savebox.db.SaveBoxDatabase
import dev.mudasir.savebox.db.SaveEntity
import dev.mudasir.savebox.db.TagEntity
import dev.mudasir.savebox.model.Save
import dev.mudasir.savebox.model.SaveDraft
import dev.mudasir.savebox.model.SaveIntent
import dev.mudasir.savebox.model.SaveStatus
import dev.mudasir.savebox.model.SaveType
import dev.mudasir.savebox.model.SourceApp
import dev.mudasir.savebox.util.DAY_MS
import dev.mudasir.savebox.util.nowMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** All persistence goes through here. Local-first: everything lives in SQLite on the device. */
class SaveRepository(
    driver: SqlDriver,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = ::nowMillis,
) {
    private val db = SaveBoxDatabase(driver)
    private val q = db.saveBoxQueries

    // ---------- Reads ----------

    fun observeSaves(): Flow<List<Save>> =
        combine(
            q.selectAll().asFlow().mapToList(dispatcher),
            q.selectAllTags().asFlow().mapToList(dispatcher),
        ) { saves, tags ->
            val tagsById = tags.groupBy({ it.saveId }, { it.tag })
            saves.map { it.toModel(tagsById[it.id].orEmpty()) }
        }

    fun observeSave(id: Long): Flow<Save?> = observeSaves().map { list -> list.firstOrNull { it.id == id } }

    suspend fun getSave(id: Long): Save? = withContext(dispatcher) {
        q.selectById(id).executeAsOneOrNull()?.toModel(tagsFor(id))
    }

    suspend fun findByUrl(url: String): Save? = withContext(dispatcher) {
        q.selectByUrl(url).executeAsOneOrNull()?.let { it.toModel(tagsFor(it.id)) }
    }

    suspend fun reviewCandidates(limit: Int): List<Save> = withContext(dispatcher) {
        q.reviewCandidates(limit.toLong()).executeAsList().map { it.toModel(tagsFor(it.id)) }
    }

    suspend fun countOpen(): Long = withContext(dispatcher) { q.countOpen().executeAsOne() }

    private fun tagsFor(id: Long): List<String> =
        q.selectAllTags().executeAsList().filter { it.saveId == id }.map(TagEntity::tag)

    // ---------- Writes ----------

    suspend fun add(draft: SaveDraft): Long = withContext(dispatcher) {
        val now = clock()
        db.transactionWithResult {
            q.insertSave(
                sourceApp = draft.sourceApp.name,
                url = draft.url,
                title = draft.title,
                body = draft.body,
                author = draft.author,
                thumbnailUrl = draft.thumbnailUrl,
                localImagePath = draft.localImagePath,
                ocrText = draft.ocrText,
                note = draft.note,
                type = draft.type.name,
                intent = draft.intent.name,
                status = SaveStatus.NEW.name,
                createdAt = now,
                updatedAt = now,
                lastTouchedAt = now,
            )
            val id = q.lastInsertId().executeAsOne()
            draft.tags.normalizedTags().forEach { q.insertTag(id, it) }
            id
        }
    }

    /** Fills in preview details; null values keep what is already stored. */
    suspend fun updateMetadata(id: Long, title: String?, author: String?, thumbnailUrl: String?) =
        withContext(dispatcher) { q.updateMetadata(title, author, thumbnailUrl, clock(), id) }

    suspend fun setThumbnailUrl(id: Long, url: String?) =
        withContext(dispatcher) { q.updateThumbnailUrl(url, clock(), id) }

    /** Local preview image: a downloaded thumbnail or a cover the user picked. */
    suspend fun setThumbnailPath(id: Long, path: String?) =
        withContext(dispatcher) { q.updateThumbnailPath(path, clock(), id) }

    /** Applies the tagger's result, unless the user has already edited the classification by hand. */
    suspend fun applyAutoClassification(id: Long, type: SaveType, intent: SaveIntent, extraTags: List<String>) =
        withContext(dispatcher) {
            db.transaction {
                q.updateAutoClassification(type.name, intent.name, clock(), id)
                extraTags.normalizedTags().forEach { q.insertTag(id, it) }
            }
        }

    suspend fun setClassification(id: Long, type: SaveType, intent: SaveIntent) = withContext(dispatcher) {
        val now = clock()
        q.updateClassification(type.name, intent.name, now, now, id)
    }

    suspend fun setNote(id: Long, note: String?) = withContext(dispatcher) {
        val now = clock()
        q.updateNote(note?.takeIf { it.isNotBlank() }, now, now, id)
    }

    suspend fun setTags(id: Long, tags: List<String>) = withContext(dispatcher) {
        db.transaction {
            q.deleteTagsForSave(id)
            tags.normalizedTags().forEach { q.insertTag(id, it) }
        }
    }

    suspend fun setStatus(id: Long, status: SaveStatus) = withContext(dispatcher) {
        val now = clock()
        q.updateStatus(status.name, now, now, id)
    }

    /** Opening a save moves it out of the inbox and resets its expiry clock. */
    suspend fun markOpened(id: Long) = withContext(dispatcher) { q.markOpened(clock(), id) }

    /** "Keep" in the weekly review: stays active, expiry clock resets. */
    suspend fun keep(id: Long) = setStatus(id, SaveStatus.ACTIVE)

    suspend fun setKeepForever(id: Long, keep: Boolean) = withContext(dispatcher) {
        val now = clock()
        q.updateKeepForever(if (keep) 1L else 0L, now, now, id)
    }

    suspend fun setReminder(id: Long, remindAt: Long?) = withContext(dispatcher) {
        val now = clock()
        q.updateReminder(remindAt, now, now, id)
    }

    suspend fun delete(id: Long) = withContext(dispatcher) {
        db.transaction {
            q.deleteTagsForSave(id)
            q.deleteSave(id)
        }
    }

    /** Archives open saves nobody has touched for [days] days. Returns how many were archived. */
    suspend fun runExpiry(days: Int): Long = withContext(dispatcher) {
        if (days <= 0) return@withContext 0L
        val now = clock()
        val cutoff = now - days * DAY_MS
        db.transactionWithResult {
            val count = q.countExpirable(cutoff).executeAsOne()
            if (count > 0) q.expireUntouched(now, cutoff)
            count
        }
    }

    // ---------- Settings ----------

    suspend fun getSetting(key: String): String? = withContext(dispatcher) {
        q.getSetting(key).executeAsOneOrNull()
    }

    suspend fun putSetting(key: String, value: String) = withContext(dispatcher) { q.putSetting(key, value) }

    suspend fun expiryDays(): Int = getSetting(KEY_EXPIRY_DAYS)?.toIntOrNull() ?: DEFAULT_EXPIRY_DAYS

    suspend fun setExpiryDays(days: Int) = putSetting(KEY_EXPIRY_DAYS, days.toString())

    companion object {
        const val KEY_EXPIRY_DAYS = "expiry_days"
        const val DEFAULT_EXPIRY_DAYS = 90
    }
}

internal fun List<String>.normalizedTags(): List<String> =
    map { it.trim().removePrefix("#").lowercase() }
        .filter { it.isNotEmpty() && it.length <= 40 }
        .distinct()

private fun SaveEntity.toModel(tags: List<String>) = Save(
    id = id,
    sourceApp = SourceApp.parse(sourceApp),
    url = url,
    title = title,
    body = body,
    author = author,
    thumbnailUrl = thumbnailUrl,
    thumbnailPath = thumbnailPath,
    localImagePath = localImagePath,
    ocrText = ocrText,
    note = note,
    type = SaveType.parse(type),
    intent = SaveIntent.parse(intent),
    status = SaveStatus.parse(status),
    keepForever = keepForever != 0L,
    userEdited = userEdited != 0L,
    remindAt = remindAt,
    createdAt = createdAt,
    updatedAt = updatedAt,
    lastTouchedAt = lastTouchedAt,
    tags = tags.sorted(),
)
