package com.manikant.valo.capture.statements

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate

/**
 * What the user tells the importer that the file may not say. Everything is optional: balances
 * and period come from the file when it prints them or has a running balance.
 */
data class StatementImportOptions(
    /** The account or card the statement belongs to, last 4 digits only. */
    val instrumentLast4: String? = null,
    /**
     * Overrides the opening balance the file prints or implies; required without either. As
     * printed, so an amount owed for [BalanceSemantics.OWED].
     */
    val openingBalance: Money? = null,
    /** Overrides the closing balance the file prints or implies; as printed, like [openingBalance]. */
    val closingBalance: Money? = null,
    /** Statement period as printed; defaults to the dated balance rows, else the first and last line dates. */
    val periodStart: LocalDate? = null,
    val periodEnd: LocalDate? = null,
    /**
     * What the file's amounts are in. The app always passes the account's currency, else the
     * user's home currency (`StatementImports` in `:core:data`); rupees only as the tests' default.
     */
    val currency: Currency = Currency.INR,
    /** [BalanceSemantics.OWED] for credit card and BNPL statements. */
    val balanceSemantics: BalanceSemantics = BalanceSemantics.HELD,
)
