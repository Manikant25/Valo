package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One chat bubble (K-01 history). [id] is the chat's own, rising across every conversation;
 * [conversationId] is the [ChatConversationEntity] it belongs to. [body] is the chat screen's
 * encoding of the bubble; [text] is its words as plain text for the history's search and preview,
 * null until known (bubbles from before conversations). Like the ledger, it stays in the
 * encrypted database, which is never backed up.
 */
@Entity(tableName = "chat_messages", indices = [Index("conversation_id")])
data class ChatMessageEntity(
    @PrimaryKey val id: Long,
    val body: String,
    @ColumnInfo(name = "conversation_id", defaultValue = "0") val conversationId: Long = 0,
    val text: String? = null,
)

/**
 * One conversation of the chat: [title] from its first question, [createdAt] and [updatedAt] in
 * epoch milliseconds. Its bubbles are the [ChatMessageEntity] rows with its id.
 */
@Entity(tableName = "chat_conversations", indices = [Index("updated_at")])
data class ChatConversationEntity(
    @PrimaryKey val id: Long,
    val title: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/** A conversation with its bubble count and a line of preview, as the history lists it. */
data class ChatConversationRow(
    val id: Long,
    val title: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "message_count") val messageCount: Int,
    val preview: String?,
)
