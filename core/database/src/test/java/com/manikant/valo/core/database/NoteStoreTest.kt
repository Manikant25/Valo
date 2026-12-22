package com.manikant.valo.core.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.database.fixtures.inMemoryDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Instant

@RunWith(AndroidJUnit4::class)
class NoteStoreTest {

    private val db = inMemoryDatabase()
    private val store = RoomNoteStore({ db }, Dispatchers.IO)

    @After
    fun tearDown() = db.close()

    @Test
    fun notesListOldestFirstWithTheirTextTrimmed() = runTest {
        store.add("  Payments to R. Kumar are rent ", Instant.fromEpochMilliseconds(2_000))
        store.add("The card ending 4242 is my partner's", Instant.fromEpochMilliseconds(1_000))

        val notes = store.notes.first()
        assertEquals(
            listOf("The card ending 4242 is my partner's", "Payments to R. Kumar are rent"),
            notes.map {
                it.text
            },
        )
        assertEquals(notes, store.all())
    }

    @Test
    fun editingKeepsTheNotesPlaceAndDeletingRemovesIt() = runTest {
        val first = store.add("Rent goes to R. Kumar", Instant.fromEpochMilliseconds(1_000))
        val second = store.add("Gym is a yearly plan", Instant.fromEpochMilliseconds(2_000))

        store.update(first.id, "Rent goes to R. Kumar on the 5th")
        assertEquals(
            listOf(first.copy(text = "Rent goes to R. Kumar on the 5th"), second),
            store.all(),
        )

        store.delete(first.id)
        assertEquals(listOf(second), store.all())

        store.update("missing", "nothing to change")
        assertEquals(listOf(second), store.all())
    }

    @Test
    fun forgettingEverythingDeletesEveryNote() = runTest {
        store.add("One", Instant.fromEpochMilliseconds(1))
        store.add("Two", Instant.fromEpochMilliseconds(2))
        store.deleteAll()
        assertEquals(emptyList<Any>(), store.notes.first())
    }

    @Test
    fun aBlankNoteIsNeverSaved() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { store.add("   ", Instant.fromEpochMilliseconds(1)) }
        }
        assertEquals(emptyList<Any>(), store.all())
    }
}
