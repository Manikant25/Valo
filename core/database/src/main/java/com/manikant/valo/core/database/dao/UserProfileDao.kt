package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.UserProfileEntity
import kotlinx.coroutines.flow.Flow

/** The single profile row. */
@Dao
interface UserProfileDao {

    @Upsert
    suspend fun upsert(profile: UserProfileEntity)

    @Query("SELECT * FROM user_profile WHERE id = 1")
    suspend fun get(): UserProfileEntity?

    @Query("SELECT * FROM user_profile WHERE id = 1")
    fun observe(): Flow<UserProfileEntity?>

    @Query("DELETE FROM user_profile")
    suspend fun delete()
}
