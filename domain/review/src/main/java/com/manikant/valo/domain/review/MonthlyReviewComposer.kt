package com.manikant.valo.domain.review

import com.manikant.valo.core.model.GoalContribution
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.SpendEngine
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/**
 * The monthly review's composer (APP_SPEC H-04, #46): picks the facts worth telling about a month
 * that has ended, deterministically, from the same engines the screens and the assistant's tools
 * read. Nothing is estimated: every figure is an engine's, written once as display text.
 *
 * The rules, each a fact when it applies, in this order, keeping the first [MAX_FACTS]:
 * 1. **Total** (always, for a month with anything recorded): spent, and the change from the month
 *    before as a whole percentage when that month had spending.
 * 2. **Top categories:** the (up to) three with the most spent, largest first, ties by id; the
 *    first with its share of the total.
 * 3. **Biggest change:** the category whose spending moved most from the month before, if that
 *    move is at least [CHANGE_SHARE_PERCENT]% of the month before's total. Needs a month before.
 * 4. **Recurring:** what the recurring payments found by the month's end cost in the month; the
 *    series first found recurring this month (not by the month before's end) and the price rises
 *    dated in the month.
 * 5. **Goals:** the (up to) two goals Plan ranks first whose progress is known: saved of target at
 *    the month's end, what went in during the month, and the status.
 * 6. **Refunds pending:** failed payments of this month or before still waiting today.
 * 7. **Safe to spend:** the daily amount on the month's first day and the next month's, when both
 *    are known.
 *
 * A month with no transaction at all gives no facts ([MonthlyReview.isEmpty]).
 */
class MonthlyReviewComposer(
    private val ledger: ToolLedger,
    /** Envelope goals' contributions, oldest first. */
    private val contributions: List<GoalContribution> = emptyList(),
) {
    private val text = ReviewText(ledger.style, ledger.today.year)

    /** The review of [month]; by default the calendar month before today's. */
    fun compose(month: DateRange = lastMonth(ledger.today)): MonthlyReview {
        val previous = lastMonth(month.start)
        val monthName = text.month(month.start)
        val previousName = text.month(previous.start)
        val snapshot = ledger.snapshot
        if (snapshot.within(month).isEmpty()) return MonthlyReview(month, monthName, previousName, emptyList())
        val spend = SpendEngine(snapshot)
        val context = ReviewContext(
            ledger = ledger,
            contributions = contributions,
            text = text,
            month = month,
            previous = previous,
            name = monthName,
            previousName = previousName,
            spent = spend.spent(month),
            before = spend.spent(previous),
        )
        val facts = RULES.asSequence().mapNotNull { it(context) }.take(MAX_FACTS).toList()
        return MonthlyReview(month, monthName, previousName, facts)
    }

    companion object {
        /** The most facts a review tells. */
        const val MAX_FACTS = 6

        /** A category's move counts as the biggest change only from this share of last month's total. */
        const val CHANGE_SHARE_PERCENT = SpendingFacts.CHANGE_SHARE_PERCENT

        /** The rules in the order the review tells them. */
        private val RULES: List<(ReviewContext) -> ReviewFact?> = listOf(
            SpendingFacts::total,
            SpendingFacts::topCategories,
            SpendingFacts::biggestChange,
            RecurringFacts::recurring,
            GoalFacts::goals,
            WaitingFacts::refundsPending,
            WaitingFacts::safeToSpend,
        )

        /** The calendar month before the one [day] is in. */
        fun lastMonth(day: LocalDate): DateRange {
            val before = LocalDate(day.year, day.month, 1).minus(1, DateTimeUnit.MONTH)
            return DateRange.month(before.year, before.month)
        }
    }
}
