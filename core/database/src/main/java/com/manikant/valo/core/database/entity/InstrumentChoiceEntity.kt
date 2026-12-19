package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Row for [com.manikant.valo.core.model.InstrumentChoice]: what the user decided about one
 * instrument. The ledger tables are rewritten on every rebuild; this one is only written when
 * the user decides, so it has no foreign key to `instruments`. The instrument's columns mirror
 * [InstrumentEntity].
 */
@Entity(tableName = "instrument_choices")
data class InstrumentChoiceEntity(
    @PrimaryKey @ColumnInfo(name = "instrument_id") val instrumentId: String,
    /** [com.manikant.valo.core.model.InstrumentType] name. */
    val type: String,
    val issuer: String?,
    /** Last four digits only; full account or card numbers are never stored. */
    val last4: String?,
    val label: String,
    @ColumnInfo(name = "funded_by") val fundedBy: String?,
    @ColumnInfo(name = "statement_day") val statementDay: Int?,
    @ColumnInfo(name = "due_day") val dueDay: Int?,
    @ColumnInfo(name = "confirmed_by_user") val confirmedByUser: Boolean,
    /** The instrument this one is the same as, or `null`. */
    @ColumnInfo(name = "merged_into") val mergedInto: String?,
    @ColumnInfo(name = "not_mine") val notMine: Boolean,
)
