package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.ModelAnswerEntity

@Dao
interface ModelAnswerDao {

    @Upsert
    suspend fun upsert(answer: ModelAnswerEntity)

    @Query("SELECT * FROM model_answers WHERE message_id = :messageId")
    suspend fun get(messageId: String): ModelAnswerEntity?
}
