package com.manikant.valo.core.data.assistant

import com.manikant.valo.core.database.NoteStore
import com.manikant.valo.core.model.UserNote
import kotlinx.coroutines.flow.Flow
import kotlin.time.Clock

/**
 * The user's notes (APP_SPEC §6) for the chat and "What Valo knows" (K-04): saved from
 * "remember that…" messages or added by hand, edited or deleted only by the user. Blank text is
 * never saved.
 */
interface NoteRepository {

    /** Every note, oldest first, and again whenever one changes. */
    val notes: Flow<List<UserNote>>

    suspend fun all(): List<UserNote>

    /** Saves [text] as a new note, now. */
    suspend fun add(text: String): UserNote

    suspend fun update(id: String, text: String)

    suspend fun delete(id: String)

    /** "Forget everything about me": deletes every note. Transactions stay. */
    suspend fun forgetAll()
}

/** [NoteRepository] over the database's [NoteStore], stamping new notes with [clock]. */
class DefaultNoteRepository(private val store: NoteStore, private val clock: Clock) : NoteRepository {

    override val notes: Flow<List<UserNote>> get() = store.notes

    override suspend fun all(): List<UserNote> = store.all()

    override suspend fun add(text: String): UserNote = store.add(text, clock.now())

    override suspend fun update(id: String, text: String) = store.update(id, text)

    override suspend fun delete(id: String) = store.delete(id)

    override suspend fun forgetAll() = store.deleteAll()
}
