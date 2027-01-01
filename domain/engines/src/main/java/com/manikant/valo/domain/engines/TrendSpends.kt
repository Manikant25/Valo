package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Transaction
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.roundToInt

/** One *Spent* amount in the home currency (negative for a refund), on the day it happened. */
internal class Spend(val txn: Transaction, val amount: Money, val date: LocalDate)

/**
 * The ledger's spending as [TrendEngine] adds it up: every spend and refund [SpendEngine] counts,
 * converted to the home currency at its day's rate; one with no known rate is left out.
 */
internal class TrendSpends private constructor(
    val currency: Currency,
    val spendEngine: SpendEngine,
    val all: List<Spend>,
) {

    constructor(snapshot: LedgerSnapshot, spendEngine: SpendEngine = SpendEngine(snapshot)) : this(
        snapshot.homeCurrency,
        spendEngine,
        snapshot.transactions.mapNotNull { txn ->
            val signed = spendEngine.signedSpend(txn) ?: return@mapNotNull null
            val date = snapshot.dateOf(txn)
            snapshot.toHome(signed, date)?.let { Spend(txn, it, date) }
        },
    )

    /** The same sums over only the spends [keep] accepts. */
    fun only(keep: (Spend) -> Boolean) = TrendSpends(currency, spendEngine, all.filter(keep))

    fun money(minor: Long) = Money(minor, currency)

    fun categoryOf(spend: Spend): String = spendEngine.categoryOf(spend.txn)

    fun spentIn(range: DateRange): Money = sumIn(range) { true }

    fun sumIn(range: DateRange, keep: (Spend) -> Boolean): Money =
        money(all.filter { it.date in range && keep(it) }.sumOf { it.amount.minor })

    fun <K> sumBy(range: DateRange, key: (Spend) -> K): Map<K, Money> =
        all.filter { it.date in range }.groupBy(key).mapValues { (_, items) -> money(items.sumOf { it.amount.minor }) }

    /** Per key, the average over [baseline] of what was spent by the same day of the month as [soFar] ends. */
    fun <K> averageBy(soFar: DateRange, baseline: List<DateRange>, key: (Spend) -> K): Map<K, Money> {
        val totals = baseline.map { sumBy(DateRange(it.start, sameDayIn(it, soFar.endInclusive.day)), key) }
        return totals.flatMap { it.keys }.toSet().associateWith { k ->
            money(totals.sumOf { it[k]?.minor ?: 0L } / baseline.size)
        }
    }

    fun dailyTotals(range: DateRange): Map<LocalDate, Long> = all.filter { it.date in range }
        .groupBy { it.date }
        .mapValues { (_, items) -> items.sumOf { it.amount.minor } }

    /** Running totals for the first [days] days from [start]. */
    fun running(start: LocalDate, days: Int): List<Money> {
        val range = DateRange(start, start.plus(days - 1, DateTimeUnit.DAY))
        val daily = dailyTotals(range)
        var total = 0L
        return daysOf(range).map { day ->
            total += daily[day] ?: 0L
            money(total)
        }
    }
}

/** How far [now] is above (positive) or below [usual], in whole percent; `null` when nothing is usual. */
internal fun percentChange(now: Money, usual: Money): Int? = if (usual.minor <= 0L) {
    null
} else {
    ((now.minor - usual.minor) * PERCENT.toDouble() / usual.minor).roundToInt()
}

/** [day] of [month], or its last day when the month is shorter. */
internal fun sameDayIn(month: DateRange, day: Int): LocalDate =
    month.start.plus(minOf(day, month.days) - 1, DateTimeUnit.DAY)

internal fun daysOf(range: DateRange): List<LocalDate> = (0 until range.days).map {
    range.start.plus(it, DateTimeUnit.DAY)
}

/** Up to [count] whole months before [monthStart] that the ledger covers from their first day, oldest first. */
internal fun completeMonthsBefore(monthStart: LocalDate, first: LocalDate, count: Int): List<DateRange> =
    generateSequence(monthStart.minus(1, DateTimeUnit.MONTH)) { it.minus(1, DateTimeUnit.MONTH) }
        .takeWhile { it >= first }
        .take(count)
        .map { DateRange.month(it.year, it.month) }
        .toList()
        .reversed()

/** Up to [count] whole weeks, Monday to Sunday, before [asOf]'s week, from the ledger's [first] day. */
internal fun completeWeeksBefore(asOf: LocalDate, first: LocalDate, count: Int): List<DateRange> {
    val thisMonday = asOf.minus(asOf.dayOfWeek.ordinal, DateTimeUnit.DAY)
    return generateSequence(thisMonday.minus(1, DateTimeUnit.WEEK)) { it.minus(1, DateTimeUnit.WEEK) }
        .takeWhile { it >= first }
        .take(count)
        .map { DateRange(it, it.plus(DAYS_IN_WEEK - 1, DateTimeUnit.DAY)) }
        .toList()
        .reversed()
}

internal const val PERCENT = 100
private const val DAYS_IN_WEEK = 7
