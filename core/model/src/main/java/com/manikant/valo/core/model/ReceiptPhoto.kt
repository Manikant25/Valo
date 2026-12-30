package com.manikant.valo.core.model

import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/**
 * A receipt photo the user chose to keep (#304), linked to the payment it came with by [id]: the
 * [RawMessage] id the receipt was saved under, which is the payment's source (`TxnSource.rawRef`).
 * The receipt's own details are kept with it, so the photos list reads without the ledger.
 */
data class ReceiptPhoto(
    val id: String,
    val savedAt: Instant,
    val merchant: String?,
    val amount: Money,
    val date: LocalDate,
    /** The compressed image's size in bytes. */
    val bytes: Int,
)
