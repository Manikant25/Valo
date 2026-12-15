package com.manikant.valo.core.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.database.fixtures.inMemoryDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ModelAnswerStoreTest {

    private val db = inMemoryDatabase()
    private val store = RoomModelAnswerStore({ db }, Dispatchers.IO)

    @After
    fun tearDown() = db.close()

    @Test
    fun anAnswerCountsOnlyForItsFingerprint() = runTest {
        store.save("m1", "fp-a", """{"is_txn":false}""")
        assertEquals("""{"is_txn":false}""", store.answer("m1", "fp-a"))
        assertNull(store.answer("m1", "fp-b"))
        assertNull(store.answer("m2", "fp-a"))

        store.save("m1", "fp-b", """{"is_txn":true}""")
        assertEquals("""{"is_txn":true}""", store.answer("m1", "fp-b"))
        assertNull(store.answer("m1", "fp-a"))
    }

    @Test
    fun clearingTheLedgerClearsTheAnswers() = runTest {
        store.save("m1", "fp", "{}")
        RoomLedgerStore({ db }, Dispatchers.IO).clearAll()
        assertNull(store.answer("m1", "fp"))
    }
}
