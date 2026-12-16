package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Row for [com.manikant.valo.core.model.Transaction].
 *
 * Money is a whole number of minor units (cents, paise, whole yen) plus the ISO 4217 code, never a Float or
 * Double. [balanceAfterMinor] shares [currency] with the amount; the model enforces that.
 * [occurredAt] is epoch milliseconds (UTC).
 *
 * A transaction can't point at an instrument that doesn't exist, and deleting an instrument that
 * still has transactions fails: the ledger re-points them first (e.g. when merging duplicates).
 */
@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = InstrumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["instrument_id"],
        ),
    ],
    indices = [
        Index("instrument_id", "occurred_at"),
        Index("occurred_at"),
        Index("merchant_id"),
        Index("ref_no"),
    ],
)
data class TransactionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "instrument_id") val instrumentId: String,
    /** [com.manikant.valo.core.model.TxnKind] name. */
    val kind: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    /** ISO 4217 code of [amountMinor] and [balanceAfterMinor]. */
    val currency: String,
    /** [com.manikant.valo.core.model.Direction] name. */
    val direction: String,
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
    @ColumnInfo(name = "merchant_id") val merchantId: String?,
    val counterparty: String?,
    @ColumnInfo(name = "category_id") val categoryId: String?,
    @ColumnInfo(name = "ref_no") val refNo: String?,
    @ColumnInfo(name = "balance_after_minor") val balanceAfterMinor: Long?,
    /** 0..1 extraction confidence. Not money, so a Float is fine here. */
    val confidence: Float,
    val note: String?,
)
