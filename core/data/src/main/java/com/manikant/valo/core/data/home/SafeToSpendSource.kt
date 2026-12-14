package com.manikant.valo.core.data.home

import com.manikant.valo.core.common.money.Money
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.LocalDate

/** Safe to spend today (H-01, H-02), as Home shows it. */
sealed interface SafeToSpend {
    /** The engine isn't wired in yet, or it can't work the number out (no payday, no balances). */
    data object NotAvailableYet : SafeToSpend

    data class Available(
        /** What can be spent today and still cover dues, bills and the buffer until [payday]. */
        val today: Money,
        /** The next payday, when one was detected. */
        val payday: LocalDate?,
    ) : SafeToSpend
}

/** Where Home reads safe-to-spend from; the SafeToSpend engine will provide it. */
interface SafeToSpendSource {
    val safeToSpend: Flow<SafeToSpend>
}

/** Until the SafeToSpend engine is wired in, Home says so honestly instead of showing a number. */
internal class NotAvailableSafeToSpendSource : SafeToSpendSource {
    override val safeToSpend: Flow<SafeToSpend> = flowOf(SafeToSpend.NotAvailableYet)
}
