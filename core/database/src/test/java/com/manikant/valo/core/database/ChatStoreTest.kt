package com.manikant.valo.core.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.database.fixtures.inMemoryDatabase
import com.manikant.valo.core.model.ChatConversation
import com.manikant.valo.core.model.ChatRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** Every case runs on the database's store and on the in-memory one previews and tests use. */
@RunWith(AndroidJUnit4::class)
class ChatStoreTest {

    private val db = inMemoryDatabase()
    private val stores = listOf(RoomChatStore({ db }, Dispatchers.IO), InMemoryChatStore())

    @After
    fun tearDown() = db.close()

    private fun eachStore(block: suspend (ChatStore) -> Unit) = runTest { stores.forEach { block(it) } }

    @Test
    fun aConversationComesBackInOrderAndAReworkedAnswerReplacesTheOldOne() = eachStore { store ->
        val chat = store.create("Groceries this month", T0)
        store.save(chat.id, ChatRecord(1, "answer"), T0, KEEP)
        store.save(chat.id, ChatRecord(0, "question"), T0, KEEP)
        store.save(chat.id, ChatRecord(1, "answer, worked out again"), T0 + 1.hours, KEEP)

        assertEquals(
            listOf(ChatRecord(0, "question"), ChatRecord(1, "answer, worked out again")),
            store.records(chat.id),
        )
        assertEquals(ChatConversation(chat.id, "Groceries this month", T0, T0 + 1.hours), store.conversation(chat.id))
    }

    @Test
    fun conversationsKeepTheirOwnBubblesAndRecordIdsRiseAcrossThem() = eachStore { store ->
        assertEquals(0L, store.nextRecordId())
        val first = store.create("First", T0)
        store.save(first.id, ChatRecord(0, "a"), T0, KEEP)
        val second = store.create("Second", T0 + 1.hours)
        store.save(second.id, ChatRecord(store.nextRecordId(), "b"), T0 + 1.hours, KEEP)

        assertEquals(listOf("a"), store.records(first.id).map { it.body })
        assertEquals(listOf(ChatRecord(1, "b")), store.records(second.id))
        assertEquals(2L, store.nextRecordId())
        assertEquals(second.id, store.latest()?.id)
    }

    @Test
    fun theListIsNewestFirstWithCountAndTheLatestWordsAsPreview() = eachStore { store ->
        val old = store.create("Rent", T0)
        store.save(old.id, ChatRecord(0, "{}", "Did rent go out?"), T0, KEEP)
        val recent = store.create("Fuel", T0 + 1.hours)
        store.save(recent.id, ChatRecord(1, "{}", "Fuel last month?"), T0 + 1.hours, KEEP)
        store.save(recent.id, ChatRecord(2, "{}", "You spent 2,100 on fuel."), T0 + 1.hours, KEEP)
        // A guarded answer has no words of its own: the preview skips it.
        store.save(recent.id, ChatRecord(3, "{}", ""), T0 + 2.hours, KEEP)

        val (first, second) = store.conversations()
        assertEquals("Fuel", first.conversation.title)
        assertEquals(3, first.messageCount)
        assertEquals("You spent 2,100 on fuel.", first.preview)
        assertEquals("Did rent go out?", second.preview)
    }

    @Test
    fun searchFindsTitlesAndWordsWhateverTheCaseAndPreviewsTheMatch() = eachStore { store ->
        val rent = store.create("Rent check", T0)
        store.save(rent.id, ChatRecord(0, "{}", "Did rent go out?"), T0, KEEP)
        val fuel = store.create("Fuel", T0 + 1.hours)
        store.save(fuel.id, ChatRecord(1, "{}", "How much on FASTag tolls?"), T0 + 1.hours, KEEP)
        store.save(fuel.id, ChatRecord(2, "{}", "Tolls came to 640."), T0 + 1.hours, KEEP)

        assertEquals(listOf("Rent check"), store.search("RENT").map { it.conversation.title })
        val tolls = store.search("fastag").single()
        assertEquals("Fuel", tolls.conversation.title)
        assertEquals("How much on FASTag tolls?", tolls.preview)
        assertEquals(listOf("Fuel", "Rent check"), store.search(" ").map { it.conversation.title })
        // Wildcards are taken literally.
        assertEquals(emptyList<Any>(), store.search("%_"))
    }

    @Test
    fun deletingGivesTheConversationBackForUndo() = eachStore { store ->
        val chat = store.create("Rent", T0)
        store.save(chat.id, ChatRecord(0, "q", "Rent?"), T0, KEEP)
        store.save(chat.id, ChatRecord(1, "a", "Yes."), T0, KEEP)

        val deleted = checkNotNull(store.delete(chat.id))
        assertEquals(emptyList<Any>(), store.conversations())
        assertEquals(emptyList<ChatRecord>(), store.records(chat.id))
        assertNull(store.delete(chat.id))

        store.restore(deleted)
        assertEquals(listOf(ChatRecord(0, "q", "Rent?"), ChatRecord(1, "a", "Yes.")), store.records(chat.id))
        assertEquals(chat, store.conversation(chat.id))
    }

    @Test
    fun deleteAllRemovesEveryConversation() = eachStore { store ->
        store.save(store.create("One", T0).id, ChatRecord(0, "q"), T0, KEEP)
        store.save(store.create("Two", T0).id, ChatRecord(1, "q"), T0, KEEP)
        store.deleteAll()

        assertEquals(emptyList<Any>(), store.conversations())
        assertNull(store.latest())
        assertEquals(0L, store.nextRecordId())
    }

    @Test
    fun pruningDropsOldConversationsAndAllButTheNewest() = eachStore { store ->
        val ancient = store.create("Ancient", T0)
        store.save(ancient.id, ChatRecord(0, "q"), T0, KEEP)
        val ids = (1..4).map { hour ->
            store.create("Chat $hour", T0 + hour.hours).also {
                store.save(it.id, ChatRecord(hour.toLong(), "q"), T0 + (hour * 24).hours, KEEP)
            }.id
        }

        store.prune(keep = 3, usedBefore = T0 + 1.hours)

        assertEquals(ids.drop(1).reversed(), store.conversations().map { it.conversation.id })
        assertEquals(emptyList<ChatRecord>(), store.records(ancient.id))
        assertEquals(emptyList<ChatRecord>(), store.records(ids.first()))
    }

    @Test
    fun aLongConversationKeepsItsNewestBubbles() = eachStore { store ->
        val chat = store.create("Long", T0)
        (0L..5L).forEach { store.save(chat.id, ChatRecord(it, "b$it"), T0, keepMessages = 4) }

        assertEquals(listOf(2L, 3L, 4L, 5L), store.records(chat.id).map { it.id })
    }

    @Test
    fun textAndTitleCanBeFilledInLater() = eachStore { store ->
        val chat = store.create("", T0)
        store.save(chat.id, ChatRecord(0, "q"), T0, KEEP)
        store.save(chat.id, ChatRecord(1, "a", "Known"), T0, KEEP)

        assertEquals(listOf(chat.id to ChatRecord(0, "q")), store.recordsWithoutText())
        store.setText(0, "Rent?")
        store.setTitle(chat.id, "Rent?")

        assertEquals(emptyList<Any>(), store.recordsWithoutText())
        assertEquals("Rent?", store.records(chat.id).first().text)
        assertEquals("Rent?", store.conversation(chat.id)?.title)
    }

    /** The debug "Delete everything" (and T-10 when it comes) clears every table, the chat's included. */
    @Test
    fun clearingTheDatabaseDeletesTheChat() = runTest {
        val store = stores.first()
        store.save(store.create("Rent", T0).id, ChatRecord(0, "q", "Rent?"), T0, KEEP)

        RoomLedgerStore({ db }, Dispatchers.IO).clearAll()

        assertEquals(emptyList<Any>(), store.conversations())
        assertEquals(0L, store.nextRecordId())
    }

    private companion object {
        val T0 = Instant.fromEpochMilliseconds(1_766_000_000_000)
        const val KEEP = 100
    }
}
