package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.Transaction

// Totals in the ledger's home currency ([LedgerSnapshot.homeCurrency]).

/** [txn]'s amount in the home currency at its day's rate, negated when [negative]; `null` without a rate. */
fun LedgerSnapshot.homeAmountOf(txn: Transaction, negative: Boolean = false): Money? =
    toHome(if (negative) -txn.amount else txn.amount, dateOf(txn))

internal fun LedgerSnapshot.zero(): Money = Money.zero(homeCurrency)

/** Adds amounts already in [homeCurrency]. */
internal fun LedgerSnapshot.total(amounts: Iterable<Money>): Money = amounts.sum(homeCurrency)

/**
 * Converts every one of [txns] to [homeCurrency] at its own day's rate (negated where
 * [negative] says so) and adds them up; the ones without a rate are left out and returned, with
 * their amounts added up per currency.
 */
internal fun LedgerSnapshot.sumInHome(
    txns: Iterable<Transaction>,
    negative: (Transaction) -> Boolean = { false },
): HomeSum {
    val counted = mutableListOf<Transaction>()
    val unconverted = mutableListOf<Transaction>()
    val leftOut = mutableListOf<Money>()
    var total = zero()
    txns.forEach { txn ->
        val amount = homeAmountOf(txn, negative(txn))
        if (amount == null) {
            unconverted += txn
            leftOut += if (negative(txn)) -txn.amount else txn.amount
        } else {
            counted += txn
            total += amount
        }
    }
    return HomeSum(total, counted, unconverted, perCurrency(leftOut))
}

/**
 * A total in the home currency, with what went into it and what was left out for want of a rate:
 * those transactions, and their amounts in their own currencies ([perCurrency], signed like [total]).
 */
internal class HomeSum(
    val total: Money,
    val counted: List<Transaction>,
    val unconverted: List<Transaction>,
    val notConverted: List<Money> = emptyList(),
) {
    val unconvertedIds: List<String> get() = unconverted.map { it.id }
}

/**
 * [amounts] added up per currency, for what a home-currency total had to leave out: one amount
 * per currency, in its own currency, sorted by currency code; a currency that adds up to zero is
 * dropped. Amounts in different currencies are never added together.
 */
fun perCurrency(amounts: Iterable<Money>): List<Money> = amounts.groupBy { it.currency }
    .map { (currency, list) -> list.sum(currency) }
    .filter { !it.isZero }
    .sortedBy { it.currency.code }
