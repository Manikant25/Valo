package com.manikant.valo.core.model

import com.manikant.valo.core.common.money.Money
import kotlin.time.Instant

/**
 * What a transaction means for the money map. The same names are used by the extraction schema
 * and the synthetic generator (`evals/`), so values round-trip as strings.
 */
enum class TxnKind {
    PURCHASE,
    INCOME,

    /** Between two of the user's own instruments: not spending. */
    INTERNAL_TRANSFER,

    /** Paying a credit card or BNPL bill from an account: not spending (the purchases were). */
    CARD_BILL_PAYMENT,

    /** Loading a wallet or UPI Lite: not spending. */
    TOPUP,

    /**
     * Money put into an investment (a fund, shares, a deposit, a pension scheme) on a debit, or
     * taken back out on a credit: neither spending nor income, so it stays in savings (#294).
     */
    INVESTMENT,
    ATM_WITHDRAWAL,

    /** Money back for an earlier purchase; subtracts from that purchase's category. */
    REFUND,

    /** Cancels a [FAILED] debit. */
    REVERSAL,
    FEE,
    INTEREST,
    EMI,

    /** A debit that didn't go through. */
    FAILED,
}

enum class Direction { DEBIT, CREDIT }

/**
 * One reconciled money movement on one instrument. Several sources (SMS, notification, statement
 * line) can describe the same transaction; see [TxnSource].
 */
data class Transaction(
    val id: String,
    val instrumentId: String,
    val kind: TxnKind,
    /** Always positive; [direction] says which way it moved. */
    val amount: Money,
    val direction: Direction,
    val occurredAt: Instant,
    val merchantId: String?,
    /** UPI ID or payee name for person-to-person payments. */
    val counterparty: String?,
    val categoryId: String?,
    /** UPI RRN, card auth code or cheque number. */
    val refNo: String?,
    /** Balance reported by the source right after this transaction, when it had one. */
    val balanceAfter: Money?,
    /** 0..1. Below the review threshold, the user is asked to confirm. */
    val confidence: Float,
    val note: String?,
) {
    init {
        require(!amount.isNegative) { "amount is a magnitude; use direction for the sign" }
        require(balanceAfter == null || balanceAfter.currency == amount.currency) { "balance in a different currency" }
        require(confidence in 0f..1f) { "confidence must be in 0..1, was $confidence" }
    }
}
