package com.manikant.valo.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One input the ledger is rebuilt from that the phone can't read again after a restart, unlike
 * the SMS inbox: a captured notification (Android keeps no notification history) or an imported
 * statement. [kind] says which; [body] is the input as JSON, written and read by the data layer.
 * A notification is kept as its message id (a hash), app, time, extracted fields and the
 * instrument words the ledger reads, with the payee and every digit taken out: never its text
 * (PROJECT §6).
 */
@Entity(tableName = "ledger_inputs")
data class LedgerInputEntity(@PrimaryKey val id: String, val kind: String, val body: String)
