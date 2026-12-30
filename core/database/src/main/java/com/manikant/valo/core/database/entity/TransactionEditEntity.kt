package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Row for [com.manikant.valo.core.model.TransactionEdit]: what the user changed about one
 * transaction. The ledger tables are rewritten on every rebuild; this one only when the user edits,
 * so it has no foreign key to `transactions` (an excluded transaction stays restorable).
 */
@Entity(tableName = "transaction_edits")
data class TransactionEditEntity(
    @PrimaryKey @ColumnInfo(name = "transaction_id") val transactionId: String,
    val payee: String?,
    val note: String?,
    /** [com.manikant.valo.core.model.TxnKind] name. */
    val kind: String?,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long?,
    /** ISO 4217 code of [amountMinor]. */
    val currency: String?,
    /** Epoch milliseconds. */
    @ColumnInfo(name = "occurred_at") val occurredAt: Long?,
    /** [com.manikant.valo.core.model.TransactionEdit.Hidden] name. */
    val hidden: String,
    /** The amount and date correct what Valo read from the bank. */
    @ColumnInfo(defaultValue = "0") val correction: Boolean,
)
