package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.ChatMessageEntity

@Dao
interface ChatMessageDao {

    /** Adds a bubble, or replaces one worked out again (the filter chip's edit). */
    @Upsert
    suspend fun upsert(message: ChatMessageEntity)

    /** The chat, oldest first. */
    @Query("SELECT * FROM chat_messages ORDER BY id")
    suspend fun getAll(): List<ChatMessageEntity>

    /** "Clear chat". */
    @Query("DELETE FROM chat_messages")
    suspend fun deleteAll()
}
