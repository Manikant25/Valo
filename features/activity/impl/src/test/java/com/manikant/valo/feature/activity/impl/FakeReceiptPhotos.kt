package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.receipt.ReceiptPhotos
import com.manikant.valo.core.model.ReceiptPhoto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** Kept receipt photos held in memory, one per id given. */
internal class FakeReceiptPhotos(vararg kept: String) : ReceiptPhotos {
    private val all = MutableStateFlow(kept.map(::photo))

    override val photos: Flow<List<ReceiptPhoto>> get() = all

    override suspend fun image(id: String): ByteArray? = if (all.value.any {
            it.id == id
        }
    ) {
        byteArrayOf(1, 2, 3)
    } else {
        null
    }

    override suspend fun delete(id: String) {
        all.value = all.value.filterNot { it.id == id }
    }

    private fun photo(id: String) = ReceiptPhoto(
        id = id,
        savedAt = Instant.parse("2026-12-20T05:00:00Z"),
        merchant = "Green Basket",
        amount = Money(45_000, Currency.INR),
        date = LocalDate(2026, 12, 20),
        bytes = 3,
    )
}
