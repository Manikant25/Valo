package com.manikant.valo.core.data.home

import com.manikant.valo.core.common.money.Money
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.LocalDate

/** Safe to spend today (H-01, H-02), as Home shows it. */
sealed interface SafeToSpend {
    /** Still loading, or the engine can't work the number out (no payday, no bank balance). */
    data object NotAvailableYet : SafeToSpend

    data class Available(
        /** What can be spent today and still cover dues, bills and the buffer until [payday]. */
        val today: Money,
        /** The next payday, when one was detected. */
        val payday: LocalDate?,
        /**
         * Balances with no exchange rate, per currency in its own currency: left out, so [today]
         * is lower than it could be, never higher.
         */
        val notCounted: List<Money> = emptyList(),
        /** Kept back for the goals this pay period (#243 QA-16); `null` when nothing is. */
        val goalSavings: Money? = null,
        /** The user's safety buffer, never counted as spendable (#243 QA-16); `null` without one. */
        val buffer: Money? = null,
    ) : SafeToSpend

    /**
     * There is a payday and a balance, but amounts with no exchange rate make any number wrong
     * (H-01 "Safe-to-spend incomplete"): a bill would be left out, or nothing held converts. Home
     * shows what has no rate, in its own currency, instead of a number.
     */
    data class Incomplete(
        /** Balances (and moves on them) with no rate, per currency. */
        val balances: List<Money>,
        /** Dues before payday with no rate, per currency. */
        val dues: List<Money>,
    ) : SafeToSpend
}

/** Where Home reads safe-to-spend from ([EngineSafeToSpendSource] in the app). */
interface SafeToSpendSource {
    val safeToSpend: Flow<SafeToSpend>
}

/** A source with no number, for previews and tests: Home says so instead of guessing. */
internal class NotAvailableSafeToSpendSource : SafeToSpendSource {
    override val safeToSpend: Flow<SafeToSpend> = flowOf(SafeToSpend.NotAvailableYet)
}
