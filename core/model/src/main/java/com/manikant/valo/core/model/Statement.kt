package com.manikant.valo.core.model

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import kotlinx.datetime.LocalDate

/** One line of an imported bank or card statement. */
data class StatementLine(
    val id: String,
    val date: LocalDate,
    val description: String,
    val amount: Money,
    val direction: Direction,
    val refNo: String?,
    val balanceAfter: Money?,
) {
    init {
        require(!amount.isNegative) { "amount is a magnitude; use direction for the sign" }
    }
}

/**
 * An imported statement for one instrument. Balances are what the user holds: a card or BNPL
 * statement, which prints the amount owed, has negative balances (₹1,240 owed is −₹1,240).
 */
data class Statement(
    val id: String,
    val instrumentLast4: String?,
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val openingBalance: Money,
    val closingBalance: Money,
    val lines: List<StatementLine>,
    /**
     * The instrument the user imported it for, when they picked one; it wins over
     * [instrumentLast4]. Needed for instruments without a number, such as a BNPL account.
     */
    val instrumentId: String? = null,
    /**
     * What kind of instrument it is for, when the user or the file said: an instrument first seen
     * on this statement, by [instrumentLast4], gets this type. `null` reads as a bank account.
     */
    val instrumentType: InstrumentType? = null,
) {
    /**
     * Opening balance + credits − debits must equal the closing balance (PROJECT §6). A statement
     * that doesn't balance was read wrongly and must not reach the ledger.
     */
    val balances: Boolean
        get() {
            val currency = openingBalance.currency
            val credits = lines.filter { it.direction == Direction.CREDIT }.map { it.amount }.sum(currency)
            val debits = lines.filter { it.direction == Direction.DEBIT }.map { it.amount }.sum(currency)
            return openingBalance + credits - debits == closingBalance
        }
}
