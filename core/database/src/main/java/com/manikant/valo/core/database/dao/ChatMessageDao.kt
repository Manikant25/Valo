package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.ChatConversationEntity
import com.manikant.valo.core.database.entity.ChatConversationRow
import com.manikant.valo.core.database.entity.ChatMessageEntity

/** The chat's conversations and their bubbles (K-01 history). */
@Dao
@Suppress("TooManyFunctions") // One query per thing the history does.
interface ChatMessageDao {

    /** Adds a bubble, or replaces one worked out again (the filter chip's edit). */
    @Upsert
    suspend fun upsert(message: ChatMessageEntity)

    @Upsert
    suspend fun upsertAll(messages: List<ChatMessageEntity>)

    @Upsert
    suspend fun upsertConversation(conversation: ChatConversationEntity)

    /** One conversation's bubbles, oldest first. */
    @Query("SELECT * FROM chat_messages WHERE conversation_id = :conversationId ORDER BY id")
    suspend fun messages(conversationId: Long): List<ChatMessageEntity>

    @Query("SELECT * FROM chat_conversations WHERE id = :id")
    suspend fun conversation(id: Long): ChatConversationEntity?

    /** The conversation saved to last. */
    @Query("SELECT * FROM chat_conversations ORDER BY updated_at DESC, id DESC LIMIT 1")
    suspend fun latest(): ChatConversationEntity?

    @Query("UPDATE chat_conversations SET updated_at = :updatedAt WHERE id = :id")
    suspend fun touch(id: Long, updatedAt: Long)

    @Query("UPDATE chat_conversations SET title = :title WHERE id = :id")
    suspend fun setTitle(id: Long, title: String)

    @Query("UPDATE chat_messages SET text = :text WHERE id = :id")
    suspend fun setText(id: Long, text: String)

    /** The next free bubble id, across every conversation. */
    @Query("SELECT COALESCE(MAX(id), -1) + 1 FROM chat_messages")
    suspend fun nextMessageId(): Long

    @Query("SELECT COALESCE(MAX(id), 0) + 1 FROM chat_conversations")
    suspend fun nextConversationId(): Long

    /** Every conversation, newest first, with its bubble count and latest words. */
    @Query(
        "SELECT c.id, c.title, c.created_at, c.updated_at, " +
            "(SELECT COUNT(*) FROM chat_messages m WHERE m.conversation_id = c.id) AS message_count, " +
            "(SELECT m.text FROM chat_messages m WHERE m.conversation_id = c.id AND m.text <> '' " +
            "ORDER BY m.id DESC LIMIT 1) AS preview " +
            "FROM chat_conversations c ORDER BY c.updated_at DESC, c.id DESC",
    )
    suspend fun conversations(): List<ChatConversationRow>

    /**
     * Conversations whose title or any bubble's words match [pattern] (a LIKE pattern escaped
     * with `!`), newest first; the preview is the latest matching bubble, or the latest words.
     */
    @Query(
        "SELECT c.id, c.title, c.created_at, c.updated_at, " +
            "(SELECT COUNT(*) FROM chat_messages m WHERE m.conversation_id = c.id) AS message_count, " +
            "COALESCE(" +
            "(SELECT m.text FROM chat_messages m WHERE m.conversation_id = c.id " +
            "AND m.text LIKE :pattern ESCAPE '!' ORDER BY m.id DESC LIMIT 1), " +
            "(SELECT m.text FROM chat_messages m WHERE m.conversation_id = c.id AND m.text <> '' " +
            "ORDER BY m.id DESC LIMIT 1)) AS preview " +
            "FROM chat_conversations c WHERE c.title LIKE :pattern ESCAPE '!' OR EXISTS (" +
            "SELECT 1 FROM chat_messages m WHERE m.conversation_id = c.id AND m.text LIKE :pattern ESCAPE '!') " +
            "ORDER BY c.updated_at DESC, c.id DESC",
    )
    suspend fun search(pattern: String): List<ChatConversationRow>

    /** Bubbles whose plain text isn't known yet (saved before conversations), oldest first. */
    @Query("SELECT * FROM chat_messages WHERE text IS NULL ORDER BY id")
    suspend fun missingText(): List<ChatMessageEntity>

    @Query("DELETE FROM chat_messages WHERE conversation_id = :conversationId")
    suspend fun deleteMessages(conversationId: Long)

    @Query("DELETE FROM chat_conversations WHERE id = :id")
    suspend fun deleteConversationRow(id: Long)

    /** Deletes a conversation and its bubbles together. */
    @Transaction
    suspend fun deleteConversation(id: Long) {
        deleteMessages(id)
        deleteConversationRow(id)
    }

    /** Deletes a conversation with its bubbles and returns them, or null when there is no such conversation. */
    @Transaction
    suspend fun take(id: Long): Pair<ChatConversationEntity, List<ChatMessageEntity>>? {
        val conversation = conversation(id) ?: return null
        val messages = messages(id)
        deleteConversation(id)
        return conversation to messages
    }

    /** Starts a conversation under the next free id. */
    @Transaction
    suspend fun create(title: String, at: Long): ChatConversationEntity {
        val conversation = ChatConversationEntity(nextConversationId(), title, createdAt = at, updatedAt = at)
        upsertConversation(conversation)
        return conversation
    }

    /** Puts a deleted conversation back with its bubbles ("Undo"). */
    @Transaction
    suspend fun restore(conversation: ChatConversationEntity, messages: List<ChatMessageEntity>) {
        upsertConversation(conversation)
        upsertAll(messages)
    }

    /**
     * Saves a bubble and marks its conversation as just used, together, keeping only the
     * conversation's newest [keepMessages] bubbles.
     */
    @Transaction
    suspend fun save(message: ChatMessageEntity, updatedAt: Long, keepMessages: Int) {
        upsert(message)
        touch(message.conversationId, updatedAt)
        trimMessages(message.conversationId, keepMessages - 1)
    }

    /** Deletes a conversation's bubbles older than its newest `skip + 1`. */
    @Query(
        "DELETE FROM chat_messages WHERE conversation_id = :conversationId AND id < (SELECT id FROM " +
            "chat_messages WHERE conversation_id = :conversationId ORDER BY id DESC LIMIT 1 OFFSET :skip)",
    )
    suspend fun trimMessages(conversationId: Long, skip: Int)

    /** "Delete all chats". */
    @Transaction
    suspend fun deleteAll() {
        deleteAllMessages()
        deleteAllConversations()
    }

    @Query("DELETE FROM chat_messages")
    suspend fun deleteAllMessages()

    @Query("DELETE FROM chat_conversations")
    suspend fun deleteAllConversations()

    /**
     * The retention cap: deletes conversations last used before [usedBefore], and all but the
     * newest [keep], with their bubbles.
     */
    @Transaction
    suspend fun prune(keep: Int, usedBefore: Long) {
        deleteOldConversations(keep, usedBefore)
        deleteOrphanMessages()
    }

    @Query(
        "DELETE FROM chat_conversations WHERE updated_at < :usedBefore OR id NOT IN " +
            "(SELECT id FROM chat_conversations ORDER BY updated_at DESC, id DESC LIMIT :keep)",
    )
    suspend fun deleteOldConversations(keep: Int, usedBefore: Long)

    @Query("DELETE FROM chat_messages WHERE conversation_id NOT IN (SELECT id FROM chat_conversations)")
    suspend fun deleteOrphanMessages()
}
