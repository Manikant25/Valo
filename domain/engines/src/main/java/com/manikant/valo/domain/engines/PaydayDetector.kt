package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.abs

/** When the main income arrives. */
sealed interface PaydayRule {
    /** On this day of the month (moved to the month's last day in shorter months). */
    data class DayOfMonth(val day: Int) : PaydayRule

    /** On the last day of the month, whatever its length. */
    data object LastDayOfMonth : PaydayRule
}

/** The user's payday, detected from recurring income (the user confirms it during onboarding). */
data class Payday(
    /** The payer's merchant id, or its printed name when it has none. */
    val payer: String,
    val rule: PaydayRule,
    /** The median credit. */
    val typicalAmount: Money,
    /** Every credit from the payer, oldest first. */
    val paidOn: List<LocalDate>,
) {
    /**
     * The payday that starts the pay period [date] is in: the latest credit on or before it when
     * one arrived within a month, else the scheduled day (a salary that hasn't shown up yet).
     */
    fun lastOnOrBefore(date: LocalDate): LocalDate {
        val scheduled = scheduledIn(date).takeIf { it <= date } ?: scheduledIn(date.minus(1, DateTimeUnit.MONTH))
        val actual = paidOn.lastOrNull { it <= date }
        // Salaries move a few days around holidays: an actual credit near the scheduled day wins.
        return if (actual != null &&
            abs(actual.toEpochDays() - scheduled.toEpochDays()) <= SHIFT_DAYS
        ) {
            actual
        } else {
            scheduled
        }
    }

    /** The next scheduled payday after [date]. */
    fun nextAfter(date: LocalDate): LocalDate =
        scheduledIn(date).takeIf { it > date } ?: scheduledIn(date.plus(1, DateTimeUnit.MONTH))

    private fun scheduledIn(date: LocalDate): LocalDate {
        val last = DateRange.lastDayOfMonth(date)
        return when (rule) {
            PaydayRule.LastDayOfMonth -> last
            is PaydayRule.DayOfMonth -> LocalDate(date.year, date.month, minOf(rule.day, last.day))
        }
    }

    private companion object {
        const val SHIFT_DAYS = 5L
    }
}

/**
 * Finds the user's payday from recurring income: credits from one payer in at least
 * [MIN_MONTHS] different months, on about the same day of the month (within [DAY_SPREAD] days,
 * or always at month end), with amounts that stay within 50% of each other. When several payers
 * qualify, the one paying most is the payday. Irregular income (a freelancer's clients) gives
 * none, and safe-to-spend falls back to the calendar month.
 */
class PaydayDetector(private val snapshot: LedgerSnapshot) {

    fun detect(): Payday? {
        val income = snapshot.transactions.filter {
            it.kind == TxnKind.INCOME && it.direction == Direction.CREDIT && snapshot.holdsMoney(it.instrumentId)
        }
        // One payer's credits in one currency make a candidate; candidates compare in the home currency.
        return income.groupBy { payerOf(it) to it.amount.currency }
            .mapNotNull { (key, credits) -> recurring(key.first, credits) }
            .maxWithOrNull(
                compareBy<Payday> {
                    snapshot.toHome(it.typicalAmount, it.paidOn.last())?.minor
                }.thenBy { it.paidOn.size }.thenByDescending { it.payer },
            )
    }

    private fun recurring(payer: String, credits: List<Transaction>): Payday? {
        val dates = credits.map(snapshot::dateOf).sorted()
        val months = dates.map { it.year to it.month }.toSet()
        val amounts = credits.map { it.amount }.sorted()
        // Once a month (one extra credit allowed, like a bonus), for months, in steady amounts.
        val monthly = months.size >= MIN_MONTHS && dates.size <= months.size + 1
        val steady = amounts.last().minor * 2 <= amounts.first().minor * STEADY_RATIO
        val rule = ruleFor(dates)?.takeIf { monthly && steady } ?: return null
        return Payday(payer = payer, rule = rule, typicalAmount = amounts[amounts.size / 2], paidOn = dates)
    }

    private fun ruleFor(dates: List<LocalDate>): PaydayRule? {
        val atMonthEnd = dates.all { DateRange.lastDayOfMonth(it).day - it.day <= MONTH_END_SLACK }
        val days = dates.map { it.day }.sorted()
        val typical = days[days.size / 2]
        val near = dates.all { daysFromScheduled(it, typical) <= DAY_SPREAD }
        return when {
            atMonthEnd && days.toSet().size > 1 -> PaydayRule.LastDayOfMonth
            near -> PaydayRule.DayOfMonth(typical)
            else -> null
        }
    }

    /** Days from [date] to the nearest [day] of its month or the months around it: 27 Feb is 2 days from 1 Mar. */
    private fun daysFromScheduled(date: LocalDate, day: Int): Long =
        listOf(date.minus(1, DateTimeUnit.MONTH), date, date.plus(1, DateTimeUnit.MONTH)).minOf { month ->
            val scheduled = LocalDate(month.year, month.month, minOf(day, DateRange.lastDayOfMonth(month).day))
            abs(scheduled.toEpochDays() - date.toEpochDays())
        }

    private fun payerOf(txn: Transaction): String = txn.merchantId
        ?: txn.counterparty?.lowercase()?.filter { it.isLetterOrDigit() }?.ifEmpty { null }
        ?: UNKNOWN_PAYER

    private companion object {
        const val MIN_MONTHS = 2
        const val DAY_SPREAD = 3
        const val MONTH_END_SLACK = 1

        /** The largest credit is at most 1.5 times the smallest. */
        const val STEADY_RATIO = 3
        const val UNKNOWN_PAYER = "unknown"
    }
}
