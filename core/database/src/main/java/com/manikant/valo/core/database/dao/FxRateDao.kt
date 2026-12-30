package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.FxRateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FxRateDao {

    @Upsert
    suspend fun upsertAll(rates: List<FxRateEntity>)

    @Query("SELECT * FROM fx_rates WHERE origin = :origin ORDER BY from_currency, to_currency, day")
    suspend fun byOrigin(origin: String): List<FxRateEntity>

    @Query("SELECT * FROM fx_rates WHERE origin = :origin ORDER BY from_currency, to_currency, day")
    fun observeByOrigin(origin: String): Flow<List<FxRateEntity>>

    @Query(
        "DELETE FROM fx_rates WHERE origin = :origin AND from_currency = :from AND to_currency = :to AND day = :day",
    )
    suspend fun delete(origin: String, from: String, to: String, day: String)

    @Query("DELETE FROM fx_rates WHERE origin = :origin")
    suspend fun deleteOrigin(origin: String)
}
