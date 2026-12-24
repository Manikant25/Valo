package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Budget
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus

/** A monthly budget the last three months suggest for one category. */
data class BudgetSuggestion(
    val categoryId: String,
    /** The average spent a month over the last three full months, in the home currency. */
    val monthlyAverage: Money,
    /** [monthlyAverage] rounded up to a tidy amount. */
    val suggested: Money,
)

/** How a budget is pacing this month. */
enum class PaceStatus {
    /** Spending is in line with the share of the month gone. */
    ON_TRACK,

    /** Spending is running ahead of the month: at this pace it ends over. */
    AT_RISK,

    /** Already over the budget. */
    OVER,
}

/**
 * The stretch a budget runs over: calendar months, or pay cycles from one payday to the day before
 * the next (APP_SPEC: the user's money month).
 */
fun interface BudgetPeriods {
    /** The period [date] falls in. */
    fun containing(date: LocalDate): DateRange

    /** Whether these are pay cycles rather than calendar months. */
    val payCycles: Boolean get() = false

    companion object {
        val CALENDAR = BudgetPeriods { DateRange.month(it.year, it.month) }

        /**
         * From the payday that starts [date]'s pay period to the day before the next one. A salary
         * that arrives a few days early can make two periods overlap; [BudgetEngine] cuts the
         * earlier one short.
         */
        fun payCycles(payday: Payday): BudgetPeriods = object : BudgetPeriods {
            override fun containing(date: LocalDate) =
                DateRange(payday.lastOnOrBefore(date), payday.nextAfter(date).minus(1, DateTimeUnit.DAY))

            override val payCycles = true
        }
    }
}

/** One budget in the current period: this month, or this pay cycle. */
data class BudgetPace(
    val budget: Budget,
    /** The period: a calendar month, or a pay cycle ([payCycle]). */
    val month: DateRange,
    /** Spent in the category this month so far, in the home currency. */
    val spent: Money,
    /** This month's budget: the monthly amount, plus last month's unspent amount with rollover on. */
    val limit: Money,
    /** [limit] minus [spent]; negative when over. */
    val left: Money,
    /** Share of the month gone, today included, 0 to 1. */
    val elapsed: Float,
    val status: PaceStatus,
    /** Whether [month] is a pay cycle rather than a calendar month. */
    val payCycle: Boolean = false,
) {
    /** Share of [limit] spent, from 0 (can go past 1). */
    val spentFraction: Float get() = if (limit.minor <= 0L) 1f else spent.minor.toFloat() / limit.minor
}

/**
 * Budgets (APP_SPEC P-04): suggested amounts from the last three full months, and each budget's
 * pace this period: spent against the share of the period gone. A budget runs on calendar months,
 * or on pay cycles for a user whose money month is payday to payday ([BudgetPeriods]); the amount
 * is the same either way, since a monthly payday makes a cycle about a month long.
 * Spending is what [SpendEngine] counts, by category, in the home currency; a budget in another
 * currency is converted at today's rate and left out when there is none.
 */
class BudgetEngine(private val snapshot: LedgerSnapshot) {

    /** A suggestion for every category with spending in the three full months before [today]'s, largest first. */
    fun suggestions(today: LocalDate): List<BudgetSuggestion> {
        val thisMonth = LocalDate(today.year, today.month, 1)
        val range =
            DateRange(thisMonth.minus(SUGGESTION_MONTHS, DateTimeUnit.MONTH), thisMonth.minus(1, DateTimeUnit.DAY))
        return SpendEngine(snapshot).spent(range).byCategory
            .filterValues { it.minor > 0L }
            .map { (category, total) ->
                val average = roundUpToWhole(Money(ceilDiv(total.minor, SUGGESTION_MONTHS.toLong()), total.currency))
                BudgetSuggestion(category, average, tidy(average))
            }
            .sortedWith(compareByDescending<BudgetSuggestion> { it.monthlyAverage }.thenBy { it.categoryId })
    }

    /**
     * [budget]'s pace in [today]'s period; `null` when its amount can't be converted to the home
     * currency. Rollover carries what the period before left unspent.
     */
    fun pace(budget: Budget, today: LocalDate, periods: BudgetPeriods = BudgetPeriods.CALENDAR): BudgetPace? {
        val monthly = snapshot.toHome(budget.monthly, today) ?: return null
        val month = periods.containing(today)
        val spent = spentIn(budget.categoryId, DateRange(month.start, today))
        val carried = if (budget.rollover) {
            val dayBefore = month.start.minus(1, DateTimeUnit.DAY)
            val last = periods.containing(dayBefore).let { DateRange(minOf(it.start, dayBefore), dayBefore) }
            val lastSpent = spentIn(budget.categoryId, last)
            maxOf(monthly - lastSpent, snapshot.zero())
        } else {
            snapshot.zero()
        }
        val limit = monthly + carried
        val elapsed = (month.start.daysUntil(today) + 1).toFloat() / month.days
        val share = if (limit.minor <= 0L) Float.MAX_VALUE else spent.minor.toFloat() / limit.minor
        val status = when {
            spent > limit -> PaceStatus.OVER
            share > elapsed + AHEAD_TOLERANCE -> PaceStatus.AT_RISK
            else -> PaceStatus.ON_TRACK
        }
        return BudgetPace(budget, month, spent, limit, limit - spent, elapsed, status, periods.payCycles)
    }

    private fun spentIn(categoryId: String, range: DateRange): Money =
        maxOf(SpendEngine(snapshot).spent(range).byCategory[categoryId] ?: snapshot.zero(), snapshot.zero())

    companion object {
        const val SUGGESTION_MONTHS = 3

        /** How far spending may run ahead of the month (as a share of the budget) before it is at risk. */
        const val AHEAD_TOLERANCE = 0.1f

        private const val TIDY_DIGITS = 2
        private const val TEN = 10L

        /**
         * [amount] rounded up to two significant whole-unit digits: 4,380 → 4,400; 12,345 → 13,000;
         * 87 → 87. Budgets read better as round numbers, and rounding up never squeezes one.
         */
        fun tidy(amount: Money): Money {
            val perMajor = amount.currency.minorPerMajor
            val major = ceilDiv(amount.minor, perMajor)
            var step = 1L
            while (major / step >= pow(TIDY_DIGITS)) step *= TEN
            return Money(ceilDiv(major, step) * step * perMajor, amount.currency)
        }

        private fun roundUpToWhole(amount: Money): Money {
            val perMajor = amount.currency.minorPerMajor
            return Money(ceilDiv(amount.minor, perMajor) * perMajor, amount.currency)
        }

        private fun pow(digits: Int): Long = (1..digits).fold(1L) { total, _ -> total * TEN }

        private fun ceilDiv(a: Long, b: Long): Long = -Math.floorDiv(-a, b)
    }
}
