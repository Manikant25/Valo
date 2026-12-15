package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.InstrumentChoiceEntity

/** What the user decided about instruments; kept across ledger rebuilds. */
@Dao
interface InstrumentChoiceDao {

    @Upsert
    suspend fun upsert(choice: InstrumentChoiceEntity)

    @Query("SELECT * FROM instrument_choices ORDER BY instrument_id")
    suspend fun getAll(): List<InstrumentChoiceEntity>

    @Query("DELETE FROM instrument_choices WHERE instrument_id = :instrumentId")
    suspend fun delete(instrumentId: String)
}
