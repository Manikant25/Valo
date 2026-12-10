package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.CardCycleEntity
import com.manikant.valo.core.database.entity.InstrumentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface InstrumentDao {

    @Upsert
    suspend fun upsert(instrument: InstrumentEntity)

    @Upsert
    suspend fun upsertAll(instruments: List<InstrumentEntity>)

    @Query("SELECT * FROM instruments WHERE id = :id")
    suspend fun getById(id: String): InstrumentEntity?

    @Query("SELECT * FROM instruments ORDER BY label, id")
    suspend fun getAll(): List<InstrumentEntity>

    @Query("SELECT * FROM instruments ORDER BY label, id")
    fun observeAll(): Flow<List<InstrumentEntity>>

    /** Instruments a message's "a/c XX8535" could mean; more than one when two issuers share digits. */
    @Query("SELECT * FROM instruments WHERE last4 = :last4 ORDER BY id")
    suspend fun getByLast4(last4: String): List<InstrumentEntity>

    /** Fails while the instrument still has transactions: re-point them first. */
    @Query("DELETE FROM instruments WHERE id = :id")
    suspend fun delete(id: String)

    /** Deletes every instrument (and its card cycles); fails while any transaction remains. */
    @Query("DELETE FROM instruments")
    suspend fun deleteAll()
}

/** Statement cycles of credit cards and BNPL. Dates are epoch days; lists come newest first. */
@Dao
interface CardCycleDao {

    @Upsert
    suspend fun upsert(cycle: CardCycleEntity)

    @Query("SELECT * FROM card_cycles WHERE instrument_id = :instrumentId ORDER BY statement_date DESC")
    suspend fun getForInstrument(instrumentId: String): List<CardCycleEntity>

    @Query("SELECT * FROM card_cycles WHERE instrument_id = :instrumentId ORDER BY statement_date DESC")
    fun observeForInstrument(instrumentId: String): Flow<List<CardCycleEntity>>

    @Query("SELECT * FROM card_cycles WHERE instrument_id = :instrumentId ORDER BY statement_date DESC LIMIT 1")
    suspend fun getLatest(instrumentId: String): CardCycleEntity?

    @Query("SELECT * FROM card_cycles ORDER BY instrument_id, statement_date")
    suspend fun getAll(): List<CardCycleEntity>

    @Query("DELETE FROM card_cycles")
    suspend fun deleteAll()

    /** Cycles of every card with a due date in `[fromEpochDay, untilEpochDay)`, soonest first. */
    @Query(
        "SELECT * FROM card_cycles WHERE due_date >= :fromEpochDay AND due_date < :untilEpochDay " +
            "ORDER BY due_date, instrument_id",
    )
    suspend fun getDueBetween(fromEpochDay: Long, untilEpochDay: Long): List<CardCycleEntity>
}
