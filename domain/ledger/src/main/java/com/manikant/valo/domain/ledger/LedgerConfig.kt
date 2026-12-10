package com.manikant.valo.domain.ledger

import kotlinx.datetime.TimeZone
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

/**
 * Tolerances the ledger uses to decide that two descriptions are the same money movement, or two
 * movements belong together. Every window is inclusive.
 */
data class LedgerConfig(
    /** The user's time zone: stated dates and monthly totals are read in it. */
    val zone: TimeZone = TimeZone.of("Asia/Kolkata"),
    /**
     * An SMS and an app notification without a shared reference are the same payment when they
     * agree on amount, direction and instrument and arrive this close together.
     */
    val duplicateWindow: Duration = 15.minutes,
    /** Two sources with the same reference number are the same payment only this close together. */
    val sameReferenceWindow: Duration = 3.days,
    /** A card or BNPL credit with no payee is matched to a bill-like account debit this far apart. */
    val billPaymentWindow: Duration = 3.days,
    /** A card or BNPL credit with no payee is matched to any other account debit this far apart. */
    val looseTransferWindow: Duration = 30.minutes,
    /** A refund is linked to a purchase at most this much older. */
    val refundWindow: Duration = 90.days,
    /**
     * A credit that reads like income is a refund only when a purchase from the same payer is at
     * most this much older (a return plus the merchant's refund time); see [RefundEvidence].
     */
    val inferredRefundWindow: Duration = 45.days,
    /** A reversal is linked to a failed debit at most this much older. */
    val reversalWindow: Duration = 15.days,
    /** A statement line matches a captured transaction dated at most this many days apart. */
    val statementDayTolerance: Int = 3,
    /** A bill payment without a card-side credit matches a cycle paid this many days after its due date. */
    val cycleGraceDays: Int = 5,
)
