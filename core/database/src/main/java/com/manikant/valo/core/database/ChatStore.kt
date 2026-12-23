package com.manikant.valo.core.database

import com.manikant.valo.core.database.dao.ChatMessageDao
import com.manikant.valo.core.database.entity.ChatConversationEntity
import com.manikant.valo.core.database.entity.ChatConversationRow
import com.manikant.valo.core.database.entity.ChatMessageEntity
import com.manikant.valo.core.model.ChatConversation
import com.manikant.valo.core.model.ChatConversationSummary
import com.manikant.valo.core.model.ChatRecord
import com.manikant.valo.core.model.DeletedChatConversation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlin.time.Instant

/**
 * The chat's history (K-01: stored locally), as conversations of bubbles. Bubble ids are unique
 * across conversations and rise as the chat goes on; each conversation's bubbles come back
 * oldest first. The store never reads a bubble's body.
 */
@Suppress("TooManyFunctions") // One function per thing the history does.
interface ChatStore {

    /** Every conversation, newest first. */
    suspend fun conversations(): List<ChatConversationSummary>

    /** Conversations whose title or words contain [query] (case-insensitive for Latin letters), newest first. */
    suspend fun search(query: String): List<ChatConversationSummary>

    suspend fun conversation(id: Long): ChatConversation?

    /** The conversation used last, if any. */
    suspend fun latest(): ChatConversation?

    /** [conversationId]'s bubbles, oldest first. */
    suspend fun records(conversationId: Long): List<ChatRecord>

    /** Starts a conversation with a new id. */
    suspend fun create(title: String, at: Instant): ChatConversation

    /**
     * Saves [record] in [conversationId] (replacing a stored one with the same id), marks the
     * conversation used at [at], and keeps only its newest [keepMessages] bubbles.
     */
    suspend fun save(conversationId: Long, record: ChatRecord, at: Instant, keepMessages: Int)

    /** The id for the next bubble, unique across conversations. */
    suspend fun nextRecordId(): Long

    /** Deletes a conversation with its bubbles, returning what was deleted (null if there was none). */
    suspend fun delete(id: Long): DeletedChatConversation?

    /** Puts a [deleted] conversation back as it was. */
    suspend fun restore(deleted: DeletedChatConversation)

    suspend fun deleteAll()

    /** Deletes conversations last used before [usedBefore], and all but the newest [keep]. */
    suspend fun prune(keep: Int, usedBefore: Instant)

    /** Bubbles whose plain text isn't known yet, oldest first, with their conversation's id. */
    suspend fun recordsWithoutText(): List<Pair<Long, ChatRecord>>

    suspend fun setText(recordId: Long, text: String)

    suspend fun setTitle(conversationId: Long, title: String)
}

/** [ChatStore] in the encrypted database, opened on [ioDispatcher] only. */
@Suppress("TooManyFunctions") // ChatStore's functions.
class RoomChatStore(private val database: () -> ValoDatabase, private val ioDispatcher: CoroutineDispatcher) :
    ChatStore {

    private suspend fun <T> dao(block: suspend (ChatMessageDao) -> T): T =
        withContext(ioDispatcher) { block(database().chatMessageDao()) }

    override suspend fun conversations() = dao { dao -> dao.conversations().map { it.toSummary() } }

    override suspend fun search(query: String) = dao { dao -> dao.search(likePattern(query)).map { it.toSummary() } }

    override suspend fun conversation(id: Long) = dao { it.conversation(id)?.toModel() }

    override suspend fun latest() = dao { it.latest()?.toModel() }

    override suspend fun records(conversationId: Long) =
        dao { dao -> dao.messages(conversationId).map { it.toRecord() } }

    override suspend fun create(title: String, at: Instant) = dao {
        it.create(title, at.toEpochMilliseconds()).toModel()
    }

    override suspend fun save(conversationId: Long, record: ChatRecord, at: Instant, keepMessages: Int) =
        dao { it.save(record.toEntity(conversationId), at.toEpochMilliseconds(), keepMessages) }

    override suspend fun nextRecordId() = dao { it.nextMessageId() }

    override suspend fun delete(id: Long) = dao { dao ->
        dao.take(id)?.let { (conversation, messages) ->
            DeletedChatConversation(conversation.toModel(), messages.map { it.toRecord() })
        }
    }

    override suspend fun restore(deleted: DeletedChatConversation) = dao { dao ->
        val id = deleted.conversation.id
        dao.restore(deleted.conversation.toEntity(), deleted.records.map { it.toEntity(id) })
    }

    override suspend fun deleteAll() = dao { it.deleteAll() }

    override suspend fun prune(keep: Int, usedBefore: Instant) =
        dao { it.prune(keep, usedBefore.toEpochMilliseconds()) }

    override suspend fun recordsWithoutText() =
        dao { dao -> dao.missingText().map { it.conversationId to it.toRecord() } }

    override suspend fun setText(recordId: Long, text: String) = dao { it.setText(recordId, text) }

    override suspend fun setTitle(conversationId: Long, title: String) = dao { it.setTitle(conversationId, title) }

    private companion object {
        /** [query] as a LIKE pattern that matches it anywhere, with `%`, `_` and `!` (the escape) taken literally. */
        fun likePattern(query: String): String =
            "%" + query.trim().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%"

        fun ChatMessageEntity.toRecord() = ChatRecord(id, body, text)

        fun ChatRecord.toEntity(conversationId: Long) = ChatMessageEntity(id, body, conversationId, text)

        fun ChatConversationEntity.toModel() = ChatConversation(
            id,
            title,
            Instant.fromEpochMilliseconds(createdAt),
            Instant.fromEpochMilliseconds(updatedAt),
        )

        fun ChatConversation.toEntity() =
            ChatConversationEntity(id, title, createdAt.toEpochMilliseconds(), updatedAt.toEpochMilliseconds())

        fun ChatConversationRow.toSummary() = ChatConversationSummary(
            ChatConversationEntity(id, title, createdAt, updatedAt).toModel(),
            messageCount,
            preview.orEmpty(),
        )
    }
}

/** A [ChatStore] that lasts as long as the process (tests, previews). */
@Suppress("TooManyFunctions") // ChatStore's functions.
class InMemoryChatStore : ChatStore {
    private val lock = Any()
    private val conversations = mutableMapOf<Long, ChatConversation>()

    /** Bubble id → (conversation id, bubble). */
    private val records = sortedMapOf<Long, Pair<Long, ChatRecord>>()

    override suspend fun conversations() = synchronized(lock) { newestFirst().map { summary(it, null) } }

    override suspend fun search(query: String): List<ChatConversationSummary> = synchronized(lock) {
        val needle = query.trim()
        newestFirst().mapNotNull { conversation ->
            val hit = recordsOf(conversation.id).lastOrNull { it.text.orEmpty().contains(needle, ignoreCase = true) }
            if (hit == null &&
                !conversation.title.contains(needle, ignoreCase = true)
            ) {
                null
            } else {
                summary(conversation, hit)
            }
        }
    }

    override suspend fun conversation(id: Long) = synchronized(lock) { conversations[id] }

    override suspend fun latest() = synchronized(lock) { newestFirst().firstOrNull() }

    override suspend fun records(conversationId: Long) = synchronized(lock) { recordsOf(conversationId) }

    override suspend fun create(title: String, at: Instant) = synchronized(lock) {
        ChatConversation((conversations.keys.maxOrNull() ?: 0) + 1, title, at, at).also { conversations[it.id] = it }
    }

    override suspend fun save(conversationId: Long, record: ChatRecord, at: Instant, keepMessages: Int) =
        synchronized(lock) {
            records[record.id] = conversationId to record
            conversations[conversationId]?.let { conversations[conversationId] = it.copy(updatedAt = at) }
            recordsOf(conversationId).dropLast(keepMessages).forEach { records.remove(it.id) }
        }

    override suspend fun nextRecordId() = synchronized(lock) { (records.keys.maxOrNull() ?: -1) + 1 }

    override suspend fun delete(id: Long) = synchronized(lock) {
        val conversation = conversations.remove(id) ?: return@synchronized null
        val removed = recordsOf(id)
        removed.forEach { records.remove(it.id) }
        DeletedChatConversation(conversation, removed)
    }

    override suspend fun restore(deleted: DeletedChatConversation) = synchronized(lock) {
        conversations[deleted.conversation.id] = deleted.conversation
        deleted.records.forEach { records[it.id] = deleted.conversation.id to it }
    }

    override suspend fun deleteAll() = synchronized(lock) {
        conversations.clear()
        records.clear()
    }

    override suspend fun prune(keep: Int, usedBefore: Instant) = synchronized(lock) {
        newestFirst().filterIndexed { index, conversation ->
            index >= keep || conversation.updatedAt < usedBefore
        }.forEach { gone ->
            conversations.remove(gone.id)
            recordsOf(gone.id).forEach { records.remove(it.id) }
        }
    }

    override suspend fun recordsWithoutText() =
        synchronized(lock) { records.values.filter { (_, record) -> record.text == null } }

    override suspend fun setText(recordId: Long, text: String) = synchronized(lock) {
        records[recordId]?.let { (conversationId, record) ->
            records[recordId] =
                conversationId to record.copy(text = text)
        }
        Unit
    }

    override suspend fun setTitle(conversationId: Long, title: String) = synchronized(lock) {
        conversations[conversationId]?.let { conversations[conversationId] = it.copy(title = title) }
        Unit
    }

    private fun newestFirst() = conversations.values.sortedWith(
        compareByDescending<ChatConversation> {
            it.updatedAt
        }.thenByDescending { it.id },
    )

    private fun recordsOf(conversationId: Long) = records.values.filter { it.first == conversationId }.map { it.second }

    private fun summary(conversation: ChatConversation, hit: ChatRecord?): ChatConversationSummary {
        val all = recordsOf(conversation.id)
        val preview = hit?.text ?: all.lastOrNull { !it.text.isNullOrEmpty() }?.text
        return ChatConversationSummary(conversation, all.size, preview.orEmpty())
    }
}
