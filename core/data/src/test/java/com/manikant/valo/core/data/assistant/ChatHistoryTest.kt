package com.manikant.valo.core.data.assistant

import com.manikant.valo.core.database.InMemoryChatStore
import com.manikant.valo.core.model.ChatRecord
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** The conversation lifecycle: new, reopen when recent, continue, delete with undo, delete all, retention. */
class ChatHistoryTest {

    private var now = Instant.fromEpochMilliseconds(1_766_000_000_000)
    private val clock = object : Clock {
        override fun now(): Instant = now
    }
    private val store = InMemoryChatStore()
    private val history = StoredChatHistory(store, clock)

    private fun later(by: Duration) {
        now += by
    }

    @Test
    fun `with nothing kept the chat starts new`() = runTest {
        assertNull(history.resume())
    }

    @Test
    fun `a new conversation is titled from its first question and saves its bubbles`() = runTest {
        val chat = history.start("  How much did I spend\non groceries this month?  ")
        history.save(chat.id, ChatRecord(history.nextRecordId(), "q", "How much…"))
        history.save(chat.id, ChatRecord(history.nextRecordId(), "a", "You spent…"))

        assertEquals("How much did I spend on groceries this month?", chat.title)
        val thread = checkNotNull(history.open(chat.id))
        assertEquals(listOf(0L, 1L), thread.records.map { it.id })
        assertEquals(now, thread.conversation.createdAt)
    }

    @Test
    fun `a long first question is cut at a word`() {
        val title = ConversationTitle.of(
            "Pichle mahine ke comparison mein is mahine eating out pe kitna zyada kharcha hua, aur kyun?",
        )
        assertEquals("Pichle mahine ke comparison mein is mahine…", title)
        assertEquals(true, title.length <= ConversationTitle.MAX_LENGTH)
    }

    @Test
    fun `the last conversation reopens within the window and not after it`() = runTest {
        val chat = history.start("Rent?")
        history.save(chat.id, ChatRecord(0, "q", "Rent?"))

        later(ChatHistory.REOPEN_WINDOW - 1.minutes)
        assertEquals(chat.id, history.resume()?.conversation?.id)

        later(2.minutes)
        assertNull(history.resume())
        // Still in the history, to open from there.
        assertEquals(listOf(chat.id), history.conversations().map { it.conversation.id })
    }

    @Test
    fun `continuing a conversation keeps it recent`() = runTest {
        val chat = history.start("Rent?")
        history.save(chat.id, ChatRecord(0, "q", "Rent?"))
        later(3.hours)
        history.save(chat.id, ChatRecord(1, "q", "And fuel?"))
        later(3.hours)

        val resumed = checkNotNull(history.resume())
        assertEquals(chat.id, resumed.conversation.id)
        assertEquals(listOf("Rent?", "And fuel?"), resumed.records.map { it.text })
    }

    @Test
    fun `an old conversation opened from the history continues with new ids`() = runTest {
        val old = history.start("Rent?")
        history.save(old.id, ChatRecord(0, "q"))
        history.save(history.start("Fuel?").id, ChatRecord(1, "q"))
        later(1.minutes)

        history.save(old.id, ChatRecord(history.nextRecordId(), "q2"))

        assertEquals(listOf(0L, 2L), history.open(old.id)?.records?.map { it.id })
        assertEquals(old.id, history.conversations().first().conversation.id)
    }

    @Test
    fun `a deleted conversation comes back with undo`() = runTest {
        val chat = history.start("Rent?")
        history.save(chat.id, ChatRecord(0, "q", "Rent?"))

        val deleted = checkNotNull(history.delete(chat.id))
        assertNull(history.open(chat.id))
        assertNull(history.resume())

        history.restore(deleted)
        assertEquals(listOf(ChatRecord(0, "q", "Rent?")), history.open(chat.id)?.records)
    }

    @Test
    fun `delete all removes every conversation`() = runTest {
        history.save(history.start("One").id, ChatRecord(0, "q"))
        history.save(history.start("Two").id, ChatRecord(1, "q"))

        history.deleteAll()

        assertEquals(emptyList<Any>(), history.conversations())
        assertNull(history.resume())
    }

    @Test
    fun `conversations unused for too long are deleted when the chat opens`() = runTest {
        val old = history.start("Old")
        history.save(old.id, ChatRecord(0, "q"))
        later(ChatHistory.MAX_AGE - 1.days)
        val recent = history.start("Recent")
        history.save(recent.id, ChatRecord(1, "q"))
        later(2.days)

        history.resume()

        assertEquals(listOf(recent.id), history.conversations().map { it.conversation.id })
    }

    @Test
    fun `only the newest conversations are kept`() = runTest {
        repeat(ChatHistory.MAX_CONVERSATIONS + 2) { index ->
            history.save(history.start("Chat $index").id, ChatRecord(index.toLong(), "q"))
            later(1.minutes)
        }
        history.start("One more")

        val kept = history.conversations()
        assertEquals(ChatHistory.MAX_CONVERSATIONS + 1, kept.size)
        assertEquals("One more", kept.first().conversation.title)
        assertEquals(false, kept.any { it.conversation.title == "Chat 1" })
    }

    @Test
    fun `search finds words in any conversation, and a blank query lists them all`() = runTest {
        val rent = history.start("Rent?")
        history.save(rent.id, ChatRecord(0, "q", "Did rent go to the landlord?"))
        history.save(history.start("Fuel?").id, ChatRecord(1, "q", "Fuel?"))

        assertEquals(listOf(rent.id), history.search("LANDLORD").map { it.conversation.id })
        assertEquals(2, history.search("  ").size)
    }

    @Test
    fun `bubbles kept before conversations get their words and the conversation its title`() = runTest {
        val chat = store.create("", now)
        store.save(chat.id, ChatRecord(0, "user:Did rent go out?"), now, ChatHistory.MAX_MESSAGES)
        store.save(chat.id, ChatRecord(1, "valo:Yes."), now, ChatHistory.MAX_MESSAGES)
        store.save(chat.id, ChatRecord(2, "user:And fuel?"), now, ChatHistory.MAX_MESSAGES)
        store.save(chat.id, ChatRecord(3, "broken"), now, ChatHistory.MAX_MESSAGES)

        history.fillMissingText { record ->
            val (from, text) = record.body.split(":", limit = 2).takeIf { it.size == 2 } ?: return@fillMissingText null
            BubbleWords(text, asked = from == "user")
        }

        val thread = checkNotNull(history.open(chat.id))
        assertEquals("Did rent go out?", thread.conversation.title)
        assertEquals(listOf("Did rent go out?", "Yes.", "And fuel?", ""), thread.records.map { it.text })
        assertEquals("And fuel?", history.conversations().single().preview)
    }
}
