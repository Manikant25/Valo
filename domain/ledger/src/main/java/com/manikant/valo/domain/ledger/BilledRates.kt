package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.fx.FxRate
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.math.BigInteger
import kotlin.time.Duration.Companion.hours

/**
 * Exchange rates the user's own cards and accounts billed at, worked out from their alerts with
 * no server call. A spend abroad prints its amount in the foreign currency ("USD 14.99") and,
 * like the alerts before it, the instrument's balance or available limit in its own currency.
 * The balance moved by what the spend cost in that currency, so the move divided by the foreign
 * amount is the rate the bank billed at that day.
 *
 * Each instrument's transactions are walked in order, carrying its balance: a balance a message
 * printed replaces it, and an amount in the balance's currency without one moves it (a markup fee,
 * a statement line). A spend in another currency whose balance was printed, after a balance that
 * is known, gives a rate; one with no printed balance breaks the chain until the next balance.
 *
 * Whether the balance goes down with a debit (money held, a card's available limit) or up (what a
 * card owes) is read from the instrument's own same-currency pairs, down by default. A move the
 * wrong way gives nothing, and rates far from the rest for the same currency are dropped: a
 * transaction no message reported moved the balance too. Only balances messages printed are used:
 * a card statement's balance column counts what is owed, an alert's counts what is available.
 *
 * A statement line that billed a spend abroad ([Draft.billedAmount]) gives its rate exactly, ahead of
 * the balances, and is never taken for a miss. A day with several spends in one currency keeps a
 * billed one's rate, else the largest spend's, the most precise.
 */
internal object BilledRates {

    /** A rate further than this from the median of its currency's rates is taken for a miss. */
    private const val TOLERANCE_PERCENT = 20L
    private const val PERCENT = 100L

    /** At least this many rates for a currency before an outlier can be told from the rest. */
    private const val MEDIAN_MIN = 3

    /** How long before a spend abroad its markup fee's alert can come. */
    private val FEE_WINDOW = 1.hours

    /**
     * [transactions] in ledger order (time, then id); [printedBalances] the balance a message
     * printed with each one, in the instrument's currency, whatever currency the amount is in;
     * [billed] what a statement billed a spend in another currency at.
     */
    fun learn(
        transactions: List<Transaction>,
        printedBalances: Map<String, Money?>,
        billed: Map<String, Money?>,
        zone: TimeZone,
    ): List<FxRate> {
        val fromBills = transactions.mapNotNull { txn ->
            billed[txn.id]?.let { Learned(rate(txn, it, zone), txn.amount, txn.id, exact = true) }
        }
        val fromBalances = transactions.groupBy { it.instrumentId }.values
            .flatMap { own -> learnOn(own, printedBalances, zone) }
            .filter { billed[it.txnId] == null }
            .groupBy { it.rate.from to it.rate.to }.values
            .flatMap(::plausible)
        return (fromBills + fromBalances)
            .groupBy { Triple(it.rate.from, it.rate.to, it.rate.date) }.values
            .map { sameDay -> sameDay.maxWith(compareBy({ it.exact }, { it.foreign.minor })).rate }
            .sortedWith(compareBy({ it.from.code }, { it.to.code }, { it.date }))
    }

    /** A learned rate, the foreign amount it came from, and whether a statement billed it ([exact]). */
    private class Learned(val rate: FxRate, val foreign: Money, val txnId: String, val exact: Boolean = false)

    private fun learnOn(own: List<Transaction>, printed: Map<String, Money?>, zone: TimeZone): List<Learned> {
        val sense = sense(own, printed)
        var running: Money? = null
        val learned = mutableListOf<Learned>()
        for (txn in postingOrder(own, printed)) {
            val balance = printed[txn.id]
            val known = running
            val foreign = (balance ?: known)?.let { it.currency != txn.amount.currency } ?: false
            running = when {
                !foreign -> balance ?: known?.takeIf { it.currency == txn.amount.currency }?.plus(effect(txn) * sense)

                balance == null || known == null || balance.currency != known.currency -> balance

                else -> {
                    val moved = (balance - known) * sense
                    val cost = if (txn.direction == Direction.CREDIT) moved else -moved
                    if (!cost.isNegative && !cost.isZero) learned += Learned(rate(txn, cost, zone), txn.amount, txn.id)
                    balance
                }
            }
        }
        return learned
    }

    /**
     * [own] in the order the bank posted it, as far as it matters here: a spend abroad's markup
     * fee is posted after the spend, but its alert, with no balance of its own, can come first. A
     * fee without a balance whose nearest spend abroad (within [FEE_WINDOW]) comes after it, or at the same time, moves
     * to just after that spend, whose printed balance doesn't count it yet.
     */
    private fun postingOrder(own: List<Transaction>, printed: Map<String, Money?>): List<Transaction> {
        val abroad = own.filter { txn -> printed[txn.id]?.let { it.currency != txn.amount.currency } == true }
        if (abroad.isEmpty()) return own
        val spendOf = own.filter { it.kind == TxnKind.FEE && printed[it.id] == null }.mapNotNull { fee ->
            abroad.minByOrNull { (it.occurredAt - fee.occurredAt).absoluteValue }
                ?.takeIf { it.occurredAt >= fee.occurredAt && it.occurredAt - fee.occurredAt <= FEE_WINDOW }
                ?.let { fee.id to it.id }
        }.toMap()
        val feesAfter = own.filter { it.id in spendOf }.groupBy { spendOf.getValue(it.id) }
        return own.filterNot { it.id in spendOf }.flatMap { listOf(it) + feesAfter[it.id].orEmpty() }
    }

    /** What [txn] does to a balance of money held: a debit takes it away. */
    private fun effect(txn: Transaction): Money = if (txn.direction == Direction.DEBIT) -txn.amount else txn.amount

    /**
     * 1 when the instrument's balance goes down with a debit, -1 when it goes up (it counts what
     * is owed), from consecutive same-currency transactions that both printed one.
     */
    private fun sense(own: List<Transaction>, printed: Map<String, Money?>): Int {
        val votes = own.zipWithNext().sumOf { (before, after) ->
            val from = printed[before.id]
            val to = printed[after.id]
            when {
                from == null || to == null || from.currency != to.currency -> 0
                after.amount.currency != to.currency -> 0
                to - from == effect(after) -> 1
                to - from == -effect(after) -> -1
                else -> 0
            }
        }
        return if (votes < 0) -1 else 1
    }

    /** One unit of [txn]'s currency in [cost]'s, exactly: [cost] ÷ the amount, in major units. */
    private fun rate(txn: Transaction, cost: Money, zone: TimeZone): FxRate {
        val from: Currency = txn.amount.currency
        val to: Currency = cost.currency
        val day: LocalDate = txn.occurredAt.toLocalDateTime(zone).date
        return FxRate.of(from, to, day, cost.minor * from.minorPerMajor, txn.amount.minor * to.minorPerMajor)
    }

    /** The rates within [TOLERANCE_PERCENT] of their median, or all of them when there are too few to tell. */
    private fun plausible(rates: List<Learned>): List<Learned> {
        if (rates.size < MEDIAN_MIN) return rates
        val median = rates.sortedWith { a, b -> compare(a.rate, b.rate) }[rates.size / 2].rate
        return rates.filter { within(it.rate, median) }
    }

    /** a < b ⇔ a.n × b.d < b.n × a.d. */
    private fun compare(a: FxRate, b: FxRate): Int =
        (big(a.numerator) * big(b.denominator)).compareTo(big(b.numerator) * big(a.denominator))

    /** |rate − median| ≤ median × tolerance, in exact integers. */
    private fun within(rate: FxRate, median: FxRate): Boolean {
        val r = big(rate.numerator) * big(median.denominator) * big(PERCENT)
        val m = big(median.numerator) * big(rate.denominator)
        return (r - m * big(PERCENT)).abs() <= m * big(TOLERANCE_PERCENT)
    }

    private fun big(value: Long): BigInteger = BigInteger.valueOf(value)
}
