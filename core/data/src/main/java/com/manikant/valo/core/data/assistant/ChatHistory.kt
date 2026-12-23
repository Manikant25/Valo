package com.manikant.valo.core.data.assistant

import com.manikant.valo.core.database.ChatStore
import com.manikant.valo.core.database.InMemoryChatStore
import com.manikant.valo.core.model.ChatConversation
import com.manikant.valo.core.model.ChatConversationSummary
import com.manikant.valo.core.model.ChatRecord
import com.manikant.valo.core.model.DeletedChatConversation
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

/**
 * The chat's history on the phone (K-01: "History: stored locally"), as conversations. The chat
 * reopens the last conversation when it was used within [REOPEN_WINDOW], and otherwise starts a
 * new one, which is saved with its first question (titled from it, no model needed). Each
 * bubble is kept under its chat id once it is complete. The encrypted database holds it, so it
 * is never backed up and goes with the ledger's reset; nothing here logs a bubble's words.
 *
 * Retention: conversations unused for [MAX_AGE] go, only the newest [MAX_CONVERSATIONS] are
 * kept, and a conversation keeps its newest [MAX_MESSAGES] bubbles.
 */
@Suppress("TooManyFunctions") // One function per thing the chat and its history screen do.
interface ChatHistory {

    /** The conversation the chat opens with: the last one, if used within [REOPEN_WINDOW]; null starts a new one. */
    suspend fun resume(): ChatThread?

    suspend fun open(id: Long): ChatThread?

    /** Starts a conversation for [firstQuestion], titled from it. */
    suspend fun start(firstQuestion: String): ChatConversation

    /** Keeps [record] in [conversationId], replacing an earlier version of the same bubble. */
    suspend fun save(conversationId: Long, record: ChatRecord)

    /** The id for the next bubble, unique across conversations. */
    suspend fun nextRecordId(): Long

    /** Every conversation, newest first. */
    suspend fun conversations(): List<ChatConversationSummary>

    /** Conversations whose title or words contain [query], newest first. */
    suspend fun search(query: String): List<ChatConversationSummary>

    /** Deletes a conversation; what comes back can be [restore]d ("Undo"). */
    suspend fun delete(id: Long): DeletedChatConversation?

    suspend fun restore(deleted: DeletedChatConversation)

    /** "Delete all chats". */
    suspend fun deleteAll()

    /**
     * Fills in the plain text of bubbles kept before conversations (and their conversation's
     * title), with [read]: only the chat screen can read a bubble. A bubble [read] can't read
     * gets no words, and isn't tried again.
     */
    suspend fun fillMissingText(read: (ChatRecord) -> BubbleWords?)

    companion object {
        /** A conversation used within this long is reopened when the chat opens. */
        val REOPEN_WINDOW: Duration = 4.hours

        /** Conversations unused for this long are deleted. */
        val MAX_AGE: Duration = 180.days

        /** Only this many conversations are kept, the most recently used. */
        const val MAX_CONVERSATIONS = 100

        /** A conversation keeps this many of its newest bubbles (200 questions and answers). */
        const val MAX_MESSAGES = 400

        /** Nothing kept beyond the process (tests, previews). */
        fun inMemory(clock: Clock = Clock.System): ChatHistory = StoredChatHistory(InMemoryChatStore(), clock)
    }
}

/** A conversation with its bubbles, oldest first. */
data class ChatThread(val conversation: ChatConversation, val records: List<ChatRecord>)

/** A bubble's words as plain text, and whether the user [asked] it (a question, not an answer). */
data class BubbleWords(val text: String, val asked: Boolean)

/** A conversation's title: its first question, cut at a word to fit a line. */
object ConversationTitle {
    const val MAX_LENGTH = 48

    fun of(question: String): String {
        val words = question.trim().split(WHITESPACE).filter { it.isNotEmpty() }.joinToString(" ")
        if (words.length <= MAX_LENGTH) return words
        val cut = words.take(MAX_LENGTH - 1)
        val atWord = cut.substringBeforeLast(' ').takeIf { cut.contains(' ') } ?: cut
        return atWord.trimEnd(',', ';', ':', '-') + "…"
    }

    private val WHITESPACE = Regex("""\s+""")
}

/** [ChatHistory] over the database's [ChatStore], with times from [clock]. */
@Suppress("TooManyFunctions") // ChatHistory's functions.
class StoredChatHistory(private val store: ChatStore, private val clock: Clock = Clock.System) : ChatHistory {

    override suspend fun resume(): ChatThread? {
        prune()
        val latest = store.latest() ?: return null
        return if (clock.now() - latest.updatedAt <= ChatHistory.REOPEN_WINDOW) thread(latest) else null
    }

    override suspend fun open(id: Long): ChatThread? = store.conversation(id)?.let { thread(it) }

    override suspend fun start(firstQuestion: String): ChatConversation {
        prune()
        return store.create(ConversationTitle.of(firstQuestion), clock.now())
    }

    override suspend fun save(conversationId: Long, record: ChatRecord) =
        store.save(conversationId, record, clock.now(), ChatHistory.MAX_MESSAGES)

    override suspend fun nextRecordId(): Long = store.nextRecordId()

    override suspend fun conversations(): List<ChatConversationSummary> = store.conversations()

    override suspend fun search(query: String): List<ChatConversationSummary> =
        if (query.isBlank()) store.conversations() else store.search(query)

    override suspend fun delete(id: Long): DeletedChatConversation? = store.delete(id)

    override suspend fun restore(deleted: DeletedChatConversation) = store.restore(deleted)

    override suspend fun deleteAll() = store.deleteAll()

    override suspend fun fillMissingText(read: (ChatRecord) -> BubbleWords?) {
        val titled = mutableSetOf<Long>()
        for ((conversationId, record) in store.recordsWithoutText()) {
            val words = runCatching { read(record) }.getOrNull()
            store.setText(record.id, words?.text.orEmpty())
            val question = words?.takeIf { it.asked && it.text.isNotBlank() }?.text ?: continue
            // The conversation's first question titles it, unless it has a title already.
            if (titled.add(conversationId) && store.conversation(conversationId)?.title.isNullOrBlank()) {
                store.setTitle(conversationId, ConversationTitle.of(question))
            }
        }
    }

    private suspend fun thread(conversation: ChatConversation) =
        ChatThread(conversation, store.records(conversation.id))

    private suspend fun prune() =
        store.prune(keep = ChatHistory.MAX_CONVERSATIONS, usedBefore = clock.now() - ChatHistory.MAX_AGE)
}
