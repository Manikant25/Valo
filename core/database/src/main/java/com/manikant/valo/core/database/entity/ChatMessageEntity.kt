package com.manikant.valo.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One chat bubble (K-01 history). [id] is the chat's own, rising through the conversation; [body]
 * is the chat screen's encoding of the bubble. Like the ledger, it stays in the encrypted
 * database, which is never backed up.
 */
@Entity(tableName = "chat_messages")
data class ChatMessageEntity(@PrimaryKey val id: Long, val body: String)
