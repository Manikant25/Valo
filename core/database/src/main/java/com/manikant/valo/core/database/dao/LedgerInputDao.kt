package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.LedgerInputEntity

@Dao
interface LedgerInputDao {

    @Upsert
    suspend fun upsertAll(inputs: List<LedgerInputEntity>)

    @Query("SELECT * FROM ledger_inputs ORDER BY id")
    suspend fun getAll(): List<LedgerInputEntity>
}
