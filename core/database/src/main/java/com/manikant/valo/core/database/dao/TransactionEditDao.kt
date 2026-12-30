package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.TransactionEditEntity

/** What the user changed about transactions; kept across ledger rebuilds. */
@Dao
interface TransactionEditDao {

    @Upsert
    suspend fun upsert(edit: TransactionEditEntity)

    @Query("SELECT * FROM transaction_edits ORDER BY transaction_id")
    suspend fun getAll(): List<TransactionEditEntity>

    @Query("DELETE FROM transaction_edits WHERE transaction_id = :transactionId")
    suspend fun delete(transactionId: String)
}
