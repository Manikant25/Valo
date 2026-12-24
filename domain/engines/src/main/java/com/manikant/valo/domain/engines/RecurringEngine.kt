package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.abs

/** How often a recurring payment comes. */
sealed interface Cadence {

    /** The date the payment after one made on [last] is expected. */
    fun next(last: LocalDate): LocalDate

    /** Days past the expected date with no payment before the series counts as stopped. */
    val graceDays: Int

    /** Every [months] calendar months on [day] of the month (the month's last day in shorter months). */
    data class Months(val months: Int, val day: Int) : Cadence {
        override val graceDays: Int get() = MONTHS_GRACE

        override fun next(last: LocalDate): LocalDate = onDay(last.plus(months, DateTimeUnit.MONTH), day)
    }

    /** Every [days] days: a 28-day mobile plan, a weekly class. */
    data class Days(val days: Int) : Cadence {
        override val graceDays: Int get() = if (days < FORTNIGHT) WEEK_GRACE else DAYS_GRACE

        override fun next(last: LocalDate): LocalDate = last.plus(days, DateTimeUnit.DAY)
    }

    private companion object {
        const val MONTHS_GRACE = 7
        const val DAYS_GRACE = 4
        const val WEEK_GRACE = 3
        const val FORTNIGHT = 14
    }
}

/** What a recurring payment is for. */
enum class RecurringKind {
    /** A loan or card EMI. */
    EMI,

    /** A plan in the subscriptions category (streaming, software, a course), at a fixed price or not. */
    SUBSCRIPTION,

    /** Any other regular payment: utilities, rent, a mobile plan, school fees, money sent home. */
    BILL,
}

/** The price of a fixed-price series changed, starting with the payment [transactionId]. */
data class PriceChange(val on: LocalDate, val from: Money, val to: Money, val transactionId: String) {
    val increase: Boolean get() = to > from
}

/** One recurring payment found in the ledger. */
data class RecurringSeries(
    /** The merchant id, or the printed payee reduced to letters and digits. */
    val payeeId: String,
    /** A readable name from what the latest payment printed. */
    val payeeName: String,
    val kind: RecurringKind,
    val cadence: Cadence,
    /** The instrument the latest payment came from. */
    val instrumentId: String,
    val categoryId: String?,
    /** The payments in the series, oldest first. */
    val transactionIds: List<String>,
    val firstPaid: LocalDate,
    val lastPaid: LocalDate,
    val lastAmount: Money,
    /** The price for a fixed-price series; for one whose amount varies, the median of the last three. */
    val expectedAmount: Money,
    /** Every payment cost the same, apart from lasting price changes. */
    val fixedPrice: Boolean,
    /** Lasting changes of a fixed-price series, oldest first; empty when the amount varies. */
    val priceChanges: List<PriceChange>,
    /** When the next payment is expected; `null` once the series has stopped. */
    val nextExpected: LocalDate?,
) {
    val active: Boolean get() = nextExpected != null

    /** The latest price change, if it raised the price. */
    val latestIncrease: PriceChange? get() = priceChanges.lastOrNull()?.takeIf { it.increase }

    /** [expectedAmount] over a year: 12 ÷ months payments, or 365 ÷ days, rounded down. */
    val yearlyCost: Money
        get() = when (cadence) {
            is Cadence.Months -> expectedAmount * (MONTHS_IN_YEAR / cadence.months)
            is Cadence.Days -> Money(expectedAmount.minor * DAYS_IN_YEAR / cadence.days, expectedAmount.currency)
        }

    private companion object {
        const val MONTHS_IN_YEAR = 12
        const val DAYS_IN_YEAR = 365
    }
}

/** Every recurring payment found up to [asOf]: active ones by next date, then stopped ones. */
data class RecurringView(val asOf: LocalDate, val series: List<RecurringSeries>) {
    val active: List<RecurringSeries> get() = series.filter { it.active }

    /** Active series whose latest payment raised the price. */
    val priceIncreases: List<RecurringSeries> get() = active.filter { it.latestIncrease != null }
}

/**
 * Finds subscriptions, EMIs, mandates and other regular payments (PROJECT §7 `get_recurring`):
 *
 * - **Candidates:** purchases and EMIs (debits) up to the as-of date, grouped by payee
 *   ([Payees.key]); EMIs and purchases from one merchant are separate groups.
 * - **A series** is payments on one cadence: every 1, 2 or 3 calendar months on about the same
 *   day, or every 7, 14 or 28 days (within a day or two). It is built backwards from the latest
 *   payment, each step taking the payment nearest the expected date whose amount is within 2.5×
 *   of the next one. A calendar series keeps its latest payments that stay within 3 days of their
 *   median day, so it can't drift. The longest series wins; ties go to calendar months.
 * - **Price:** fixed when every run of equal amounts but the latest has at least two payments;
 *   each new run is then a price change. Otherwise the amount varies and the expected amount is
 *   the median of the last three payments.
 * - **Noise:** a fixed-price series needs [MIN_PAYMENTS] payments ([MIN_DAYS_PAYMENTS] on a
 *   cadence of days, where chance repeats are likelier) making up at least half of the payee's
 *   payments over its span. A series whose amount varies (an electricity bill) needs
 *   [MIN_VARIABLE_PAYMENTS] payments making up at least four in five, and a calendar-month
 *   cadence: a café the user visits every few days never looks like a bill.
 * - **Next date:** the cadence applied to the latest payment. A series with no payment more than
 *   a grace period (7 days for months, 3–4 for days) past its expected date has stopped
 *   (`nextExpected = null`): an EMI that ran out, a cancelled plan.
 * - **Kind:** EMI by the transaction kind; subscription in the subscriptions category, whether
 *   its price is fixed or varies (a pro-rated first month, a plan billed in another currency);
 *   bill otherwise. "Subscriptions" and "recurring" must agree on what a subscription is (#171).
 *
 * AutoPay and NACH mandates are found the same way, from the debits they make.
 */
class RecurringEngine(private val snapshot: LedgerSnapshot) {

    fun recurring(asOf: LocalDate): RecurringView {
        val payments = snapshot.transactions.filter {
            it.direction == Direction.DEBIT && it.kind in CHARGED && snapshot.dateOf(it) <= asOf
        }
        // A series is in one currency: its price is compared payment to payment, never converted.
        val series = payments.groupBy { Triple(it.kind == TxnKind.EMI, Payees.key(it), it.amount.currency) }
            .flatMap { (key, group) -> key.second?.let { payee -> seriesOf(payee, group, asOf) }.orEmpty() }
            .sortedWith(compareBy({ !it.active }, { it.nextExpected }, { it.payeeId }, { it.firstPaid }))
        return RecurringView(asOf, series)
    }

    /** Takes series out of one payee's payments, latest first, until no payment starts one. */
    private fun seriesOf(payee: String, group: List<Transaction>, asOf: LocalDate): List<RecurringSeries> {
        val pool = group.toMutableList()
        val tried = mutableSetOf<String>()
        val found = mutableListOf<RecurringSeries>()
        while (true) {
            val start = pool.lastOrNull { it.id !in tried } ?: break
            val best = Probe.entries.map { it to onOneDay(it, chain(start, pool, it)) }
                .filter { (probe, chain) -> accepted(probe, chain, group) }
                .maxByOrNull { it.second.size }
            if (best == null) {
                tried += start.id
            } else {
                found += build(payee, best.first, best.second, asOf)
                pool.removeAll(best.second.toSet())
            }
        }
        return found
    }

    /** The payments that walk back from [start] on [probe]'s cadence, oldest first. */
    private fun chain(start: Transaction, pool: List<Transaction>, probe: Probe): List<Transaction> {
        val chain = mutableListOf(start)
        while (true) {
            val current = chain.last()
            val target = probe.previous(snapshot.dateOf(current))
            val previous = pool.filter {
                it.occurredAt < current.occurredAt && it !in chain &&
                    abs(snapshot.dateOf(it).daysUntil(target)) <= probe.tolerance && steady(it.amount, current.amount)
            }.minWithOrNull(
                compareBy<Transaction>(
                    { abs(snapshot.dateOf(it).daysUntil(target)) },
                    { abs(it.amount.minor - current.amount.minor) },
                    { it.id },
                ),
            ) ?: break
            chain += previous
        }
        return chain.reversed()
    }

    /**
     * For a calendar cadence, the longest run of the latest payments whose days stay within the
     * tolerance of their median day: each step may move a few days, the series may not drift.
     */
    private fun onOneDay(probe: Probe, chain: List<Transaction>): List<Transaction> {
        if (probe.months == 0) return chain
        return (chain.size downTo 1).map { chain.takeLast(it) }.first { latest ->
            val days = latest.map { snapshot.dateOf(it) }
            days.all { daysFrom(it, medianDay(days)) <= probe.tolerance }
        }
    }

    private fun accepted(probe: Probe, chain: List<Transaction>, group: List<Transaction>): Boolean {
        val fixed = fixedPrice(runsOfEqualAmounts(chain))
        val calendar = probe.months > 0
        val minimum = when {
            !fixed -> MIN_VARIABLE_PAYMENTS
            calendar -> MIN_PAYMENTS
            else -> MIN_DAYS_PAYMENTS
        }
        if (chain.size < minimum || !(fixed || calendar)) return false
        val span = snapshot.dateOf(chain.first())..snapshot.dateOf(chain.last())
        val alongside = group.count { snapshot.dateOf(it) in span }
        return if (fixed) chain.size * 2 >= alongside else chain.size * VARIABLE_SHARE_OF >= alongside * VARIABLE_SHARE
    }

    private fun fixedPrice(runs: List<List<Transaction>>): Boolean = runs.dropLast(1).all { it.size >= 2 }

    private fun build(payee: String, probe: Probe, chain: List<Transaction>, asOf: LocalDate): RecurringSeries {
        val dates = chain.map { snapshot.dateOf(it) }
        val cadence = if (probe.months > 0) {
            Cadence.Months(probe.months, medianDay(dates))
        } else {
            Cadence.Days(dates.zipWithNext { a, b -> a.daysUntil(b) }.sorted().let { it[it.size / 2] })
        }
        val runs = runsOfEqualAmounts(chain)
        val fixed = fixedPrice(runs)
        val last = chain.last()
        val expected = if (fixed) last.amount else chain.takeLast(MEDIAN_OF).map { it.amount }.sorted()[1]
        val next = cadence.next(dates.last())
        return RecurringSeries(
            payeeId = payee,
            payeeName = Payees.name(last) ?: payee,
            kind = when {
                last.kind == TxnKind.EMI -> RecurringKind.EMI
                last.categoryId == SUBSCRIPTIONS -> RecurringKind.SUBSCRIPTION
                else -> RecurringKind.BILL
            },
            cadence = cadence,
            instrumentId = last.instrumentId,
            categoryId = last.categoryId,
            transactionIds = chain.map { it.id },
            firstPaid = dates.first(),
            lastPaid = dates.last(),
            lastAmount = last.amount,
            expectedAmount = expected,
            fixedPrice = fixed,
            priceChanges = if (fixed) {
                runs.zipWithNext { before, after ->
                    PriceChange(
                        snapshot.dateOf(after.first()),
                        before.first().amount,
                        after.first().amount,
                        after.first().id,
                    )
                }
            } else {
                emptyList()
            },
            nextExpected = next.takeIf { asOf <= it.plus(cadence.graceDays, DateTimeUnit.DAY) },
        )
    }

    private fun runsOfEqualAmounts(chain: List<Transaction>): List<List<Transaction>> =
        chain.fold(mutableListOf<MutableList<Transaction>>()) { runs, txn ->
            if (runs.lastOrNull()?.last()?.amount == txn.amount) runs.last() += txn else runs += mutableListOf(txn)
            runs
        }

    /** The larger is at most 2.5 times the smaller. */
    private fun steady(a: Money, b: Money): Boolean =
        maxOf(a, b).minor * STEADY_DENOMINATOR <= minOf(a, b).minor * STEADY_NUMERATOR

    private fun medianDay(dates: List<LocalDate>): Int = dates.map { it.day }.sorted().let { it[it.size / 2] }

    /** How a chain is searched for: a step back of [months] months or [days] days, within [tolerance] days. */
    @Suppress("MagicNumber") // A table of cadences: each number is named by its entry.
    private enum class Probe(val months: Int, val days: Int, val tolerance: Int) {
        MONTHLY(1, 0, 3),
        EVERY_TWO_MONTHS(2, 0, 3),
        QUARTERLY(3, 0, 3),
        WEEKLY(0, 7, 1),
        FORTNIGHTLY(0, 14, 2),
        EVERY_FOUR_WEEKS(0, 28, 2),
        ;

        fun previous(date: LocalDate): LocalDate =
            if (months > 0) date.minus(months, DateTimeUnit.MONTH) else date.minus(days, DateTimeUnit.DAY)
    }

    companion object {
        /** The v1 subscriptions category. */
        const val SUBSCRIPTIONS = "subscriptions"

        const val MIN_PAYMENTS = 3
        const val MIN_DAYS_PAYMENTS = 4
        const val MIN_VARIABLE_PAYMENTS = 4

        private val CHARGED = setOf(TxnKind.PURCHASE, TxnKind.EMI)
        private const val STEADY_NUMERATOR = 5
        private const val STEADY_DENOMINATOR = 2
        private const val MEDIAN_OF = 3

        /** A series whose amount varies is at least 4 in 5 of the payee's payments over its span. */
        private const val VARIABLE_SHARE = 4
        private const val VARIABLE_SHARE_OF = 5
    }
}

/** [month]'s [day], or its last day when the month is shorter. */
internal fun onDay(month: LocalDate, day: Int): LocalDate =
    LocalDate(month.year, month.month, minOf(day, DateRange.lastDayOfMonth(month).day))

/** Days from [date] to the nearest [day] of its month or the months around it: 30 Jan is 2 days from 1 Feb. */
internal fun daysFrom(date: LocalDate, day: Int): Int =
    listOf(date.minus(1, DateTimeUnit.MONTH), date, date.plus(1, DateTimeUnit.MONTH)).minOf { month ->
        abs(onDay(month, day).daysUntil(date))
    }
