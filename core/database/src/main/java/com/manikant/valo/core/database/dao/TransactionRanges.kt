package com.manikant.valo.core.database.dao

import com.manikant.valo.core.database.entity.TransactionEntity
import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

// Instant-based forms of the TransactionDao range queries: [from, until).

suspend fun TransactionDao.getByInstrument(
    instrumentId: String,
    from: Instant,
    until: Instant,
): List<TransactionEntity> = getByInstrument(instrumentId, from.toEpochMilliseconds(), until.toEpochMilliseconds())

fun TransactionDao.observeByInstrument(
    instrumentId: String,
    from: Instant,
    until: Instant,
): Flow<List<TransactionEntity>> =
    observeByInstrument(instrumentId, from.toEpochMilliseconds(), until.toEpochMilliseconds())

suspend fun TransactionDao.getInRange(from: Instant, until: Instant): List<TransactionEntity> =
    getInRange(from.toEpochMilliseconds(), until.toEpochMilliseconds())

fun TransactionDao.observeInRange(from: Instant, until: Instant): Flow<List<TransactionEntity>> =
    observeInRange(from.toEpochMilliseconds(), until.toEpochMilliseconds())
