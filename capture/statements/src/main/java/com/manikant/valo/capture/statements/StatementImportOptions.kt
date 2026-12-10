package com.manikant.valo.capture.statements

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate

/**
 * What the user tells the importer that the file may not say. Everything is optional: balances
 * and period come from the file when it has a running balance.
 */
data class StatementImportOptions(
    /** The account or card the statement belongs to, last 4 digits only. */
    val instrumentLast4: String? = null,
    /** Overrides the opening balance derived from the running balance; required without one. */
    val openingBalance: Money? = null,
    /** Overrides the closing balance derived from the running balance; required without one. */
    val closingBalance: Money? = null,
    /** Statement period as printed; defaults to the first and last line dates. */
    val periodStart: LocalDate? = null,
    val periodEnd: LocalDate? = null,
    val currency: Currency = Currency.INR,
)
