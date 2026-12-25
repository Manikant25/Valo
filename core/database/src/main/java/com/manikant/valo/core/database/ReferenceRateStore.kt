package com.manikant.valo.core.database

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

    /**
     * Adds [rates] to the stored ones, at once: a day and pair already stored takes the new rate,
     * and every other stored day stays. A download holds only the latest 90 days, so replacing
     * would drop the rates older spends and balances were converted with (#243 QA-29).
     */
    suspend fun merge(rates: List<FxRate>)
}

/** [ReferenceRateStore] in the encrypted database, opened on [ioDispatcher] only. */
class RoomReferenceRateStore(private val database: () -> ValoDatabase, private val ioDispatcher: CoroutineDispatcher) :
    ReferenceRateStore {

    override val rates: Flow<List<FxRate>> =
        flow { emitAll(database().fxRateDao().observeByOrigin(FxRateEntity.REFERENCE)) }
            .map { rows -> rows.map { it.toModel() } }
            .flowOn(ioDispatcher)

    override suspend fun merge(rates: List<FxRate>) = withContext(ioDispatcher) {
        // One upsert is one transaction: the rates arrive all together or not at all.
        database().fxRateDao().upsertAll(rates.map { it.toEntity(FxRateEntity.REFERENCE) })
    }
}
