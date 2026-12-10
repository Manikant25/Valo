package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey

/**
 * Row for [com.manikant.valo.core.model.CardCycle]: one per instrument and statement date. Dates
 * are epoch days (days since 1970-01-01), so they sort and compare as numbers. All amounts share
 * [currency].
 */
@Entity(
    tableName = "card_cycles",
    primaryKeys = ["instrument_id", "statement_date"],
    foreignKeys = [
        ForeignKey(
            entity = InstrumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["instrument_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class CardCycleEntity(
    @ColumnInfo(name = "instrument_id") val instrumentId: String,
    @ColumnInfo(name = "statement_date") val statementDate: Long,
    @ColumnInfo(name = "due_date") val dueDate: Long,
    @ColumnInfo(name = "total_due_minor") val totalDueMinor: Long?,
    @ColumnInfo(name = "min_due_minor") val minDueMinor: Long?,
    @ColumnInfo(name = "paid_minor") val paidMinor: Long,
    val currency: String,
)
