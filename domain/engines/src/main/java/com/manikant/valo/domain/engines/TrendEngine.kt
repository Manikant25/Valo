package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.math.abs

/**
 * Trends in the user's spending (Home's Trends card and the Trends page). Everything is worked out
 * from *Spent* ([SpendEngine]: purchases, EMIs, fees and interest, minus refunds), in the home
 * currency at each day's rate; a spend with no known rate is left out, as everywhere.
 *
 * **Usual** is the average over the complete months before this one (up to [BASELINE_MONTHS]),
 * compared by the same day of the month: on the 12th, this month's first 12 days against those
 * months' first 12 days. A month counts as complete only if the ledger covers it from its first
 * day, so the month a user started in never drags "usual" down. Until there is one such month,
 * nothing is a trend.
 *
 * Trends, each with a score so one can be picked as the day's hot trend:
 * - **Pace:** this month so far is at least [PACE_MIN_PERCENT]% above or below usual, from day
 *   [MIN_DAY] (the first week swings too much). Score: the percent over 10, at most [MAX_SCORE].
 * - **Category:** a category the user spent in this month and in [REGULAR_MONTHS] usual months is
 *   at least [CATEGORY_MIN_PERCENT]% above or below its usual, by at least
 *   [CATEGORY_MIN_SHARE_PERCENT]% of the usual total so far. Only purchases and their refunds
 *   count, never a regular payment ([RecurringEngine]), EMI or fee: those move with their due
 *   dates. Score: the percent (capped at [CATEGORY_PERCENT_CAP]) over 50. The top
 *   [MAX_CATEGORY_TRENDS] only. Payee changes on the page count the same way.
 * - **Weekend:** over the recent days a weekend day costs at least 1.5 times a weekday, with
 *   enough of each ([HabitTrends.weekend]). A standing habit, so it scores lower: the ratio's
 *   excess over 1.
 * - **Streak:** at least [HabitTrends.MIN_STREAK] days in a row before today under the usual daily
 *   spend. Score: half a point a day, capped.
 * - **Recurring:** a regular payment paid in the last [RECENT_DAYS] days that is new (first paid
 *   within [NEW_SERIES_DAYS] days) or whose price rise that payment confirmed ([RecurringEngine]).
 */
class TrendEngine(private val snapshot: LedgerSnapshot) {

    private val spends = TrendSpends(snapshot)
    private val habits = HabitTrends(spends, snapshot)
    private val zero = spends.money(0)
    private val firstDate: LocalDate? = snapshot.transactions.minOfOrNull { snapshot.dateOf(it) }

    fun trends(asOf: LocalDate): TrendsView {
        val first =
            firstDate
                ?: return TrendsView(asOf, emptyList(), null, emptyList(), emptyList(), emptyList(), emptyList(), null)
        val month = DateRange.month(asOf.year, asOf.month)
        val completeMonths = completeMonthsBefore(month.start, first, MONTHLY_COUNT)
        val baseline = completeMonths.takeLast(BASELINE_MONTHS)
        val soFar = DateRange(month.start, asOf)
        val recent = HabitTrends.recentRange(asOf, first)
        val recurring = RecurringEngine(snapshot).recurring(asOf)
        val regular = recurring.series.flatMap { it.transactionIds }.toSet()
        // Bills, EMIs and fees move with their due dates, not with habits: categories and payees leave them out.
        val chosen = spends.only { it.txn.kind in DISCRETIONARY && it.txn.id !in regular }
        val pace = if (baseline.isEmpty()) null else pace(month, asOf, baseline)
        val early = asOf.day < MIN_DAY
        // Early in a month there's too little of it to compare: the moves are about last month instead.
        val movesPeriod = if (early) completeMonths.lastOrNull() else soFar
        val movesBaseline = if (early) completeMonths.dropLast(1).takeLast(BASELINE_MONTHS) else baseline
        val categories = if (movesPeriod == null || movesBaseline.isEmpty()) {
            emptyList()
        } else {
            categoryMoves(chosen, movesPeriod, movesBaseline)
        }
        val trends = pace?.let {
            listOfNotNull(paceTrend(it, asOf), recent?.let(habits::weekend), habits.streak(asOf, baseline, first)) +
                categoryTrends(chosen, categories, CategoryContext(it, asOf, baseline, completeMonths)) +
                recurringTrends(recurring, asOf)
        }.orEmpty()
        return TrendsView(
            asOf = asOf,
            trends = trends.sortedByDescending { it.score },
            pace = pace,
            weekly = completeWeeksBefore(asOf, first, WEEKLY_COUNT).map { PeriodTotal(it, spends.spentIn(it)) },
            monthly = completeMonths.map { PeriodTotal(it, spends.spentIn(it)) },
            categories = categories,
            payees = if (movesPeriod == null || movesBaseline.isEmpty()) {
                emptyList()
            } else {
                payeeMoves(chosen, movesPeriod, movesBaseline)
            },
            early = early,
            movesPeriod = movesPeriod.takeIf { categories.isNotEmpty() },
            rhythm = recent?.let(habits::rhythm),
        )
    }

    private fun pace(month: DateRange, asOf: LocalDate, baseline: List<DateRange>): PaceSeries {
        val spent = spends.running(month.start, asOf.day)
        val byMonth = baseline.map { spends.running(it.start, it.days) }
        // A shorter month has stopped by then: it counts at its month-end total.
        val byDay = (0 until month.days).map { d -> byMonth.map { it[minOf(d, it.lastIndex)].minor } }
        val today = spent.last().minor
        return PaceSeries(
            month = month,
            spent = spent,
            usual = byDay.map { spends.money(it.sum() / it.size) },
            low = byDay.map { spends.money(it.min()) },
            high = byDay.map { spends.money(it.max()) },
            projected = spends.money(today + today / asOf.day * (month.days - asOf.day)),
            months = baseline.size,
        )
    }

    private fun paceTrend(pace: PaceSeries, asOf: LocalDate): Trend? {
        val spent = pace.spent.last()
        val usual = pace.usual[asOf.day - 1]
        val percent = percentChange(spent, usual)?.takeIf { asOf.day >= MIN_DAY && abs(it) >= PACE_MIN_PERCENT }
        return percent?.let {
            val series = TrendSeries(pace.spent, pace.usual)
            Trend.Pace(asOf.day, spent, usual, it, series, minOf(abs(it) / PACE_SCORE_UNIT, MAX_SCORE))
        }
    }

    private fun categoryMoves(spends: TrendSpends, soFar: DateRange, baseline: List<DateRange>): List<CategoryMove> {
        val now = spends.sumBy(soFar, spends::categoryOf)
        val usual = spends.averageBy(soFar, baseline, spends::categoryOf)
        return (now.keys + usual.keys).map { id ->
            val n = now[id] ?: zero
            val u = usual[id] ?: zero
            CategoryMove(id, n, u, percentChange(n, u) ?: if (n.minor > 0) PERCENT else 0)
        }
            .filter { it.now.minor != 0L || it.usual.minor != 0L }
            .sortedWith(
                compareByDescending<CategoryMove> {
                    abs(it.now.minor - it.usual.minor)
                }.thenBy { it.categoryId },
            )
    }

    /** What a category trend is judged against: the pace (for the usual total), today and the months before. */
    private class CategoryContext(
        val pace: PaceSeries,
        val asOf: LocalDate,
        val baseline: List<DateRange>,
        val months: List<DateRange>,
    )

    /**
     * Categories well above or below usual, that the user spent in this month and in most usual
     * months (a one-off trip isn't a habit to compare with), by at least a share of the usual total.
     */
    private fun categoryTrends(spends: TrendSpends, moves: List<CategoryMove>, context: CategoryContext): List<Trend> {
        val day = context.asOf.day
        val usualTotal = context.pace.usual[day - 1].minor
        val regularIn = context.baseline.map { m ->
            spends.sumBy(m, spends::categoryOf).filterValues { it.minor > 0 }.keys
        }
        val needed = minOf(REGULAR_MONTHS, context.baseline.size)
        return moves
            .filter {
                day >= MIN_DAY && it.now.minor > 0 && it.usual.minor > 0 &&
                    abs(it.percent) >= CATEGORY_MIN_PERCENT
            }
            .filter { move -> regularIn.count { move.categoryId in it } >= needed }
            .filter { abs(it.now.minor - it.usual.minor) * PERCENT >= usualTotal * CATEGORY_MIN_SHARE_PERCENT }
            .map { move ->
                val history = context.months.takeLast(SPARK_MONTHS).map { m ->
                    spends.sumIn(DateRange(m.start, sameDayIn(m, day))) { spends.categoryOf(it) == move.categoryId }
                }
                val series = TrendSeries(history + move.now, List(history.size + 1) { move.usual })
                Trend.Category(move, series, minOf(abs(move.percent), CATEGORY_PERCENT_CAP) / CATEGORY_SCORE_UNIT)
            }
            .sortedByDescending { it.score }
            .take(MAX_CATEGORY_TRENDS)
    }

    private fun payeeMoves(spends: TrendSpends, soFar: DateRange, baseline: List<DateRange>): List<PayeeMove> {
        val now = spends.sumBy(soFar) { Payees.key(it.txn) }
        val usual = spends.averageBy(soFar, baseline) { Payees.key(it.txn) }
        return (now.keys + usual.keys).filterNotNull().mapNotNull { key ->
            val mine = spends.all.filter { Payees.key(it.txn) == key }
            mine.maxByOrNull { it.txn.occurredAt }?.let { latest ->
                PayeeMove(
                    payeeKey = key,
                    payeeName = Payees.name(latest.txn) ?: key,
                    categoryId = mine.groupBy(spends::categoryOf)
                        .maxByOrNull { (_, items) ->
                            items.sumOf { it.amount.minor }
                        }?.key ?: SpendEngine.UNCATEGORIZED,
                    now = now[key] ?: zero,
                    usual = usual[key] ?: zero,
                    payments = mine.count { it.date in soFar && it.amount.minor > 0 },
                )
            }
        }
            .filter { it.change.minor != 0L }
            .sortedWith(compareByDescending<PayeeMove> { abs(it.change.minor) }.thenBy { it.payeeKey })
            .take(MAX_PAYEES)
    }

    private fun recurringTrends(recurring: RecurringView, asOf: LocalDate): List<Trend> {
        val since = asOf.minus(RECENT_DAYS, DateTimeUnit.DAY)
        return recurring.active.filter { it.lastPaid > since }.mapNotNull { series ->
            val amounts = series.transactionIds.mapNotNull(snapshot::transaction)
                .mapNotNull { snapshot.toHome(it.amount, snapshot.dateOf(it)) }
            // A new price counts once it lasts, so the latest payment confirms a rise from the one before.
            val increase = series.latestIncrease?.takeIf { it.on > asOf.minus(PRICE_CHANGE_DAYS, DateTimeUnit.DAY) }
            val isNew = series.firstPaid > asOf.minus(NEW_SERIES_DAYS, DateTimeUnit.DAY)
            val amount = snapshot.toHome(series.lastAmount, series.lastPaid)
            val from: Money? = increase?.let { snapshot.toHome(it.from, it.on) }
            val chart = amount?.let { TrendSeries(amounts, List(amounts.size) { amount }) }
            when {
                amount == null || chart == null -> null

                increase != null -> Trend.Recurring(
                    series.payeeName,
                    amount,
                    increase.on,
                    from,
                    chart,
                    PRICE_INCREASE_SCORE,
                )

                isNew -> Trend.Recurring(series.payeeName, amount, series.lastPaid, null, chart, NEW_RECURRING_SCORE)

                else -> null
            }
        }
    }

    companion object {
        const val BASELINE_MONTHS = 3
        const val MONTHLY_COUNT = 12
        const val WEEKLY_COUNT = 13
        const val MIN_DAY = 7
        const val PACE_MIN_PERCENT = 10
        const val CATEGORY_MIN_PERCENT = 25
        const val CATEGORY_MIN_SHARE_PERCENT = 10
        const val CATEGORY_PERCENT_CAP = 150
        const val REGULAR_MONTHS = 2
        const val MAX_CATEGORY_TRENDS = 2
        const val MAX_PAYEES = 5
        const val RECENT_DAYS = 7
        const val NEW_SERIES_DAYS = 100
        const val PRICE_CHANGE_DAYS = 45

        private const val SPARK_MONTHS = 6
        private const val PACE_SCORE_UNIT = 10.0
        private const val CATEGORY_SCORE_UNIT = 50.0
        private const val MAX_SCORE = 5.0
        private val DISCRETIONARY = setOf(TxnKind.PURCHASE, TxnKind.REFUND)
        private const val PRICE_INCREASE_SCORE = 1.6
        private const val NEW_RECURRING_SCORE = 1.2
    }
}
