package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * Row for [com.manikant.valo.core.model.fx.FxRate]: one unit of [fromCurrency] is worth
 * [numerator] ÷ [denominator] of [toCurrency] on [day], an exact fraction, never a Double.
 * [origin] says where it came from: `BILLED` (worked out from the user's own alerts, rewritten
 * with the ledger), `REFERENCE` (downloaded, when the user allowed it) or `MANUAL` (one the user
 * set for a currency and day).
 */
@Entity(tableName = "fx_rates", primaryKeys = ["origin", "from_currency", "to_currency", "day"])
data class FxRateEntity(
    val origin: String,
    /** ISO 4217 codes. */
    @ColumnInfo(name = "from_currency") val fromCurrency: String,
    @ColumnInfo(name = "to_currency") val toCurrency: String,
    /** ISO date, `2026-03-05`. */
    val day: String,
    val numerator: Long,
    val denominator: Long,
) {
    companion object {
        const val BILLED = "BILLED"
        const val REFERENCE = "REFERENCE"
        const val MANUAL = "MANUAL"
    }
}
