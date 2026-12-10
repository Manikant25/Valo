package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Row for [com.manikant.valo.core.model.Instrument]. Enums are stored by name, so reordering an
 * enum never changes stored data; renaming a constant needs a migration.
 */
@Entity(
    tableName = "instruments",
    indices = [Index("last4"), Index("funded_by")],
)
data class InstrumentEntity(
    @PrimaryKey val id: String,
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
)
