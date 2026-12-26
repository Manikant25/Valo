package com.manikant.valo.core.data.fixture

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.InstrumentType
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

/**
 * A generator persona's ground truth, as far as the debug screens compare with it: the size of
 * its ledger (`ledger.json`) and its monthly totals (`totals.json`). Instrument ids are the
 * generator's, not the ledger's.
 */
data class FixtureTruth(
    val persona: String,
    val messageCount: Int,
    /** Generator message class (`transaction`, `otp`, `promo`, `scam`…) → count. */
    val messagesByClass: Map<String, Int>,
    /** Every transaction in its ledger, reported or not. */
    val transactionCount: Int,
    val instruments: List<TruthInstrument>,
    val cycleCount: Int,
    val statementCount: Int,
    val months: List<TruthMonth>,
    /**
     * The day the persona was cut at (the device's today when it was loaded, QA-42): nothing after
     * it was loaded. `null` when the whole persona was.
     */
    val today: LocalDate? = null,
    /** Transactions an SMS or notification reported. */
    val reportedByMessages: Int = transactionCount,
    /** Transactions only an imported statement shows (bank, card and BNPL entries no message reported). */
    val onStatementsOnly: Int = 0,
) {
    /** What the app could have captured: what messages reported, and with [withStatements] what statements added. */
    fun reportedTransactions(withStatements: Boolean): Int =
        reportedByMessages + if (withStatements) onStatementsOnly else 0

    /**
     * Cash, UPI Lite and wallet spends nothing reported (with [withStatements], else also what only
     * a statement shows): in the truth, never in a ledger built from messages and statements.
     */
    fun unreportedTransactions(withStatements: Boolean): Int = transactionCount - reportedTransactions(withStatements)
}

data class TruthInstrument(val id: String, val type: InstrumentType, val last4: String?, val issuer: String?)

/** One month of `totals.json`; amounts by instrument are keyed by the generator's instrument ids. */
data class TruthMonth(
    val month: YearMonth,
    val spent: Money,
    val spentByCategory: Map<String, Money>,
    val cashIn: Money,
    val cashOut: Money,
    val cashNet: Money,
    val owed: Money,
    val owedByInstrument: Map<String, Money>,
    val unexplained: Money,
    /** Instrument → its balance at the start and at the end of the month (owed, for cards and BNPL). */
    val balances: Map<String, Pair<Money, Money>>,
    /**
     * `false` while the month isn't over at [FixtureTruth.today], or a statement covering part of
     * it isn't out yet: its totals then can't match, so they aren't checked.
     */
    val complete: Boolean = true,
)
