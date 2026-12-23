package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalContribution
import com.manikant.valo.core.model.GoalTracking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.monthsUntil
import kotlinx.datetime.plus

/** How a goal is doing. */
enum class GoalStatus {
    /** Saved the whole target. */
    DONE,

    /** At the recent pace it is reached on or before its date. */
    ON_TRACK,

    /** At the recent pace it is reached after its date. */
    BEHIND,

    /** Nothing was put in lately, so there is no date to project. */
    NO_PACE,

    /** The savings account's balance isn't known (or has no exchange rate): progress can't be shown. */
    UNKNOWN,
}

/** One movement in a goal's timeline: a contribution, or money in or out of its savings account. */
data class GoalMovement(val date: LocalDate, val amount: Money)

/** A goal with its progress, in the goal's own currency. */
data class GoalProgress(
    val goal: Goal,
    val today: LocalDate,
    /** What is saved so far; `null` when it can't be known ([GoalStatus.UNKNOWN]). */
    val saved: Money?,
    /** What is still to save, never below zero; `null` with [saved]. */
    val remaining: Money?,
    /** What has to go in every month from now to reach the target by its date, rounded up to whole units. */
    val requiredMonthly: Money?,
    /** What went in per 30 days over the last 90 days (net of money taken out; never below zero). */
    val monthlyPace: Money,
    /** When the target is reached at [monthlyPace]; `null` without a pace or a known balance. */
    val projectedDate: LocalDate?,
    val status: GoalStatus,
    /** Contributions or account movements, oldest first. */
    val movements: List<GoalMovement>,
) {
    /** Share of the target saved, 0 to 1; `null` when unknown. */
    val fraction: Float?
        get() = saved?.let { saved ->
            if (goal.target.minor <= 0L) 1f else (saved.minor.toFloat() / goal.target.minor).coerceIn(0f, 1f)
        }

    /** Days the projected date is after the target date (negative when early); `null` without a projection. */
    val daysLate: Int? get() = projectedDate?.let { goal.targetDate.daysUntil(it) }
}

/**
 * Goals (PROJECT §7 `get_goal_status`, APP_SPEC P-02 and P-03): what is saved, what must go in each
 * month to make the date, and when the goal is reached at the recent pace.
 *
 * - **Virtual envelope:** saved = the sum of the user's [GoalContribution]s (in the goal's
 *   currency); pace = contributions over the last 90 days, per 30 days.
 * - **Savings account:** saved = the account's balance today ([HeldBalances], converted to the
 *   goal's currency at today's rate); pace = the account's net inflow over the last 90 days, per
 *   30 days. Valo finds the transfers in; nothing has to be logged.
 *
 * The required monthly amount spreads what is left over the calendar months to the target date
 * (at least one), rounded up so it never understates. The projected date adds `remaining ÷ pace`
 * 30-day months to today, rounded up to a whole day.
 */
class GoalEngine(private val snapshot: LedgerSnapshot) {

    fun progress(
        goal: Goal,
        contributions: List<GoalContribution>,
        today: LocalDate,
        anchors: List<BalanceAnchor> = emptyList(),
    ): GoalProgress {
        val currency = goal.target.currency
        val window = DateRange(today.minus(PACE_DAYS - 1, DateTimeUnit.DAY), today)
        val (saved, movements) = when (goal.tracking) {
            GoalTracking.VIRTUAL_ENVELOPE -> {
                val own = contributions.filter { it.goalId == goal.id && it.amount.currency == currency }
                    .sortedBy { it.date }
                own.map { it.amount }.sum(currency) to own.map { GoalMovement(it.date, it.amount) }
            }

            GoalTracking.SAVINGS_ACCOUNT -> accountBalance(goal, today, anchors) to accountMovements(goal, today)
        }
        val inWindow = movements.filter { it.date in window }.map { it.amount }.sum(currency)
        val pace = perMonth(maxOf(inWindow, Money.zero(currency)), PACE_DAYS)
        if (saved == null) {
            return GoalProgress(goal, today, null, null, null, pace, null, GoalStatus.UNKNOWN, movements)
        }
        val remaining = maxOf(goal.target - saved, Money.zero(currency))
        val projected = projectedDate(remaining, pace, today)
        val status = when {
            remaining.isZero -> GoalStatus.DONE
            projected == null -> GoalStatus.NO_PACE
            projected <= goal.targetDate -> GoalStatus.ON_TRACK
            else -> GoalStatus.BEHIND
        }
        return GoalProgress(
            goal = goal,
            today = today,
            saved = saved,
            remaining = remaining,
            requiredMonthly = requiredMonthly(remaining, today, goal.targetDate),
            monthlyPace = pace,
            projectedDate = projected,
            status = status,
            movements = movements,
        )
    }

    /** The projected date if [extraMonthly] more went in each month (a cut's saving, P-03's what-if). */
    fun whatIf(progress: GoalProgress, extraMonthly: Money): LocalDate? {
        val remaining = progress.remaining ?: return null
        return projectedDate(remaining, progress.monthlyPace + extraMonthly, progress.today)
    }

    /**
     * Days a purchase of [spend] (in the goal's currency) would push the goal back: the money comes
     * out of what would have gone in, at the recent pace. `null` when there is no pace to measure
     * it by; zero when the goal is already reached.
     */
    fun delayDays(progress: GoalProgress, spend: Money): Int? {
        val saved = progress.saved ?: return null
        val remaining = checkNotNull(progress.remaining)
        val remainingAfter = maxOf(progress.goal.target - (saved - spend), Money.zero(progress.goal.target.currency))
        val before = projectedDate(remaining, progress.monthlyPace, progress.today)
        val after = projectedDate(remainingAfter, progress.monthlyPace, progress.today)
        return when {
            remainingAfter == remaining -> 0
            before == null || after == null -> null
            else -> before.daysUntil(after)
        }
    }

    private fun accountBalance(goal: Goal, today: LocalDate, anchors: List<BalanceAnchor>): Money? = goal.instrumentId
        ?.let { id -> HeldBalances(snapshot).at(today, anchors).firstOrNull { it.instrumentId == id }?.balance }
        ?.let { snapshot.convert(it, goal.target.currency, today) }

    /** Money in and out of the goal's account over the last year, converted to the goal's currency. */
    private fun accountMovements(goal: Goal, today: LocalDate): List<GoalMovement> {
        val id = goal.instrumentId ?: return emptyList()
        val since = today.minus(1, DateTimeUnit.YEAR)
        return snapshot.transactions
            .filter { it.instrumentId == id && snapshot.dateOf(it) in since..today }
            .sortedBy { it.occurredAt }
            .mapNotNull { txn ->
                val signed = if (txn.direction == Direction.CREDIT) txn.amount else -txn.amount
                val date = snapshot.dateOf(txn)
                snapshot.convert(signed, goal.target.currency, date)?.let { GoalMovement(date, it) }
            }
    }

    companion object {
        /** Days the recent pace is measured over. */
        const val PACE_DAYS = 90

        /** [total] over [days], per 30 days, rounded down to whole units. */
        internal fun perMonth(total: Money, days: Int): Money {
            val perMajor = total.currency.minorPerMajor
            val monthly = total.minor * CutSimulator.DAYS_PER_MONTH / days
            return Money(monthly / perMajor * perMajor, total.currency)
        }

        /** [remaining] spread over the calendar months to [targetDate] (at least one), rounded up to whole units. */
        fun requiredMonthly(remaining: Money, today: LocalDate, targetDate: LocalDate): Money {
            if (remaining.isZero || remaining.isNegative) return Money.zero(remaining.currency)
            val whole = today.monthsUntil(targetDate)
            val months = maxOf(1, if (today.plus(whole, DateTimeUnit.MONTH) < targetDate) whole + 1 else whole)
            val perMajor = remaining.currency.minorPerMajor
            val each = ceilDiv(remaining.minor, months.toLong())
            return Money(ceilDiv(each, perMajor) * perMajor, remaining.currency)
        }

        /** Today plus [remaining] ÷ [pace] 30-day months, rounded up to a day; `null` without a pace. */
        fun projectedDate(remaining: Money, pace: Money, today: LocalDate): LocalDate? = when {
            remaining.isZero || remaining.isNegative -> today

            pace.isZero || pace.isNegative -> null

            else -> {
                val days = ceilDiv(remaining.minor * CutSimulator.DAYS_PER_MONTH, pace.minor)
                if (days > MAX_PROJECTION_DAYS) null else today.plus(days.toInt(), DateTimeUnit.DAY)
            }
        }

        /** A projection further out than this (about 100 years) is no projection. */
        private const val MAX_PROJECTION_DAYS = 36_500L

        private fun ceilDiv(a: Long, b: Long): Long = -Math.floorDiv(-a, b)
    }
}
