package com.manikant.valo.core.database

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.entity.ReceiptPhotoEntity
import com.manikant.valo.core.database.entity.ReceiptPhotoSummaryRow
import com.manikant.valo.core.database.mapper.currencyOf
import com.manikant.valo.core.model.ReceiptPhoto
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** Kept receipt photos (#304), in the encrypted database. */
interface ReceiptPhotoStore {

    /** Every kept photo's details, newest first, and again whenever one changes. */
    val photos: Flow<List<ReceiptPhoto>>

    /** Keeps [image] (compressed) for the receipt saved under [photo]'s id, replacing any earlier one. */
    suspend fun save(photo: ReceiptPhoto, image: ByteArray)

    /** The kept image for [id], or null when there is none. */
    suspend fun image(id: String): ByteArray?

    suspend fun delete(id: String)
}

/** [ReceiptPhotoStore] in the encrypted database, opened on [ioDispatcher] only. */
class RoomReceiptPhotoStore(private val database: () -> ValoDatabase, private val ioDispatcher: CoroutineDispatcher) :
    ReceiptPhotoStore {

    override val photos: Flow<List<ReceiptPhoto>> =
        flow { emitAll(database().receiptPhotoDao().observeSummaries()) }
            .map { rows -> rows.map { it.toModel() } }
            .flowOn(ioDispatcher)

    override suspend fun save(photo: ReceiptPhoto, image: ByteArray) = withContext(ioDispatcher) {
        database().receiptPhotoDao().upsert(
            ReceiptPhotoEntity(
                rawRef = photo.id,
                savedAt = photo.savedAt.toEpochMilliseconds(),
                merchant = photo.merchant,
                amountMinor = photo.amount.minor,
                currency = photo.amount.currency.code,
                day = photo.date.toString(),
                image = image,
            ),
        )
    }

    override suspend fun image(id: String): ByteArray? = withContext(ioDispatcher) {
        database().receiptPhotoDao().image(id)
    }

    override suspend fun delete(id: String) = withContext(ioDispatcher) { database().receiptPhotoDao().delete(id) }
}

private fun ReceiptPhotoSummaryRow.toModel() = ReceiptPhoto(
    id = rawRef,
    savedAt = Instant.fromEpochMilliseconds(savedAt),
    merchant = merchant,
    amount = Money(amountMinor, currencyOf(currency)),
    date = LocalDate.parse(day),
    bytes = bytes,
)
