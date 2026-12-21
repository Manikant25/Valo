package com.manikant.valo.core.database

import com.manikant.valo.core.database.entity.UserNoteEntity
import com.manikant.valo.core.model.UserNote
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.time.Instant

/**
 * The user's notes (APP_SPEC §6, K-04), oldest first. Kept apart from the ledger: rebuilding it
 * never touches them. Text is stored trimmed; a blank note is never saved.
 */
interface NoteStore {

    /** Every note, oldest first, and again whenever one changes. */
    val notes: Flow<List<UserNote>>

    suspend fun all(): List<UserNote>

    /** Saves [text] as a new note made at [at]. */
    suspend fun add(text: String, at: Instant): UserNote

    /** Changes the text of note [id]; nothing happens when there is no such note. */
    suspend fun update(id: String, text: String)

    suspend fun delete(id: String)

    /** "Forget everything about me": every note goes. */
    suspend fun deleteAll()
}

/** [NoteStore] in the encrypted database, opened on [ioDispatcher] only. */
class RoomNoteStore(private val database: () -> ValoDatabase, private val ioDispatcher: CoroutineDispatcher) :
    NoteStore {

    override val notes: Flow<List<UserNote>> =
        flow { emitAll(database().userNoteDao().observeAll()) }
            .map { rows -> rows.map { it.toModel() } }
            .flowOn(ioDispatcher)

    override suspend fun all(): List<UserNote> =
        withContext(ioDispatcher) { database().userNoteDao().getAll().map { it.toModel() } }

    override suspend fun add(text: String, at: Instant): UserNote {
        val note = UserNote(UUID.randomUUID().toString(), cleaned(text), at)
        withContext(ioDispatcher) { database().userNoteDao().upsert(note.toEntity()) }
        return note
    }

    override suspend fun update(id: String, text: String) = withContext(ioDispatcher) {
        val dao = database().userNoteDao()
        val stored = dao.getAll().firstOrNull { it.id == id } ?: return@withContext
        dao.upsert(UserNoteEntity(id, cleaned(text), ByteArray(0), stored.createdAt))
    }

    override suspend fun delete(id: String) = withContext(ioDispatcher) { database().userNoteDao().delete(id) }

    override suspend fun deleteAll() = withContext(ioDispatcher) { database().userNoteDao().deleteAll() }

    private fun UserNoteEntity.toModel() = UserNote(id, text, Instant.fromEpochMilliseconds(createdAt))

    // Notes are matched by their words for now, so no embedding is stored.
    private fun UserNote.toEntity() = UserNoteEntity(id, text, ByteArray(0), createdAt.toEpochMilliseconds())
}

/** A [NoteStore] that lasts as long as the process (tests, previews). */
class InMemoryNoteStore(initial: List<UserNote> = emptyList()) : NoteStore {
    private val state = MutableStateFlow(initial)
    private var next = initial.size

    override val notes: Flow<List<UserNote>> = state.asStateFlow()

    override suspend fun all(): List<UserNote> = state.value

    override suspend fun add(text: String, at: Instant): UserNote {
        val note = UserNote("note-${next++}", cleaned(text), at)
        state.update { it + note }
        return note
    }

    override suspend fun update(id: String, text: String) =
        state.update { notes -> notes.map { if (it.id == id) it.copy(text = cleaned(text)) else it } }

    override suspend fun delete(id: String) = state.update { notes -> notes.filterNot { it.id == id } }

    override suspend fun deleteAll() = state.update { emptyList() }
}

private fun cleaned(text: String): String = text.trim().also { require(it.isNotEmpty()) { "a note can't be blank" } }
