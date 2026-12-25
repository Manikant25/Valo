package com.manikant.valo.core.database

import androidx.room.withTransaction
import com.manikant.valo.core.database.entity.FxRateEntity
import com.manikant.valo.core.database.mapper.toEntity
import com.manikant.valo.core.database.mapper.toModel
import com.manikant.valo.core.model.fx.FxRate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Downloaded reference rates (the daily exchange-rate file the user turned on), as published:
 * one base currency into each other. Kept apart from the ledger, so a rebuild never touches them.
 */
interface ReferenceRateStore {

    /** The stored rates, and again whenever they change. */
    val rates: Flow<List<FxRate>>

    /** Replaces every stored rate with [rates], at once. */
    suspend fun replace(rates: List<FxRate>)
}

/** [ReferenceRateStore] in the encrypted database, opened on [ioDispatcher] only. */
class RoomReferenceRateStore(private val database: () -> ValoDatabase, private val ioDispatcher: CoroutineDispatcher) :
    ReferenceRateStore {

    override val rates: Flow<List<FxRate>> =
        flow { emitAll(database().fxRateDao().observeByOrigin(FxRateEntity.REFERENCE)) }
            .map { rows -> rows.map { it.toModel() } }
            .flowOn(ioDispatcher)

    override suspend fun replace(rates: List<FxRate>) = withContext(ioDispatcher) {
        val db = database()
        db.withTransaction {
            db.fxRateDao().deleteOrigin(FxRateEntity.REFERENCE)
            db.fxRateDao().upsertAll(rates.map { it.toEntity(FxRateEntity.REFERENCE) })
        }
    }
}
