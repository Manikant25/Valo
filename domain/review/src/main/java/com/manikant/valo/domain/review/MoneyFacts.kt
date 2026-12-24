package com.manikant.valo.domain.review

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalContribution
import com.manikant.valo.domain.engines.GoalEngine
import com.manikant.valo.domain.engines.GoalProgress
import com.manikant.valo.domain.engines.GoalStatus
import com.manikant.valo.domain.engines.MoneyWaitingEngine
import com.manikant.valo.domain.engines.RecurringEngine
import com.manikant.valo.domain.engines.RecurringKind
import com.manikant.valo.domain.engines.RecurringSeries
import com.manikant.valo.domain.engines.SafeToSpend
import com.manikant.valo.domain.engines.SafeToSpendEngine
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** Rule 4: what the recurring payments cost in the month, new series and price rises. */
internal object RecurringFacts {

    private const val MAX_NAMED = 2
    private const val MAX_LINES = 4

    fun recurring(c: ReviewContext): ReviewFact? {
        val snapshot = c.snapshot
        val text = c.text
        val paid = RecurringEngine(snapshot).recurring(c.month.endInclusive).series.flatMap { s ->
            s.transactionIds.mapNotNull(snapshot::transaction)
                .filter { snapshot.dateOf(it) in c.month }
                .mapNotNull { txn -> snapshot.toHome(txn.amount, snapshot.dateOf(txn))?.let { s to it } }
        }
        if (paid.isEmpty()) return null
        val total = paid.map { it.second }.sum(c.home)
        val known = RecurringEngine(snapshot).recurring(c.previous.endInclusive).series.map(::key).toSet()
        val inMonth = paid.map { it.first }.distinct()
        val fresh = inMonth.filter { key(it) !in known }.sortedBy { it.payeeId }.take(MAX_NAMED)
        val rise = inMonth.mapNotNull { s -> s.latestIncrease?.takeIf { it.on in c.month }?.let { s to it } }
            .minByOrNull { it.first.payeeId }
        val perSeries = paid.groupBy({ it.first }, { it.second }).map { (s, amounts) -> s to amounts.sum(c.home) }
            .sortedWith(compareByDescending<Pair<RecurringSeries, Money>> { it.second }.thenBy { it.first.payeeId })
        val freshText = if (fresh.isEmpty()) "" else " New this month: ${text.list(fresh.map { name(c, it) })}."
        val riseText = rise?.let { (s, change) ->
            " ${name(c, s)} went up from ${text.money(change.from)} to ${text.money(change.to)}."
        }.orEmpty()
        val subscriptions = inMonth.count { it.kind == RecurringKind.SUBSCRIPTION }
        val payments = text.count(paid.size, "payment")
        return ReviewFact(
            kind = FactKind.RECURRING,
            title = "Recurring payments",
            headline = text.money(total),
            caption = "$payments, ${text.count(subscriptions, "subscription")}",
            lines = perSeries.take(MAX_LINES).map { (s, amount) -> FactLine(name(c, s), text.money(amount)) },
            pill = when {
                rise != null -> "Price went up"
                fresh.isNotEmpty() -> "${fresh.size} new"
                else -> null
            },
            tone = if (rise != null) FactTone.WATCH else FactTone.NOTE,
            sentence = "Recurring payments came to ${text.money(total)} across $payments.$freshText$riseText",
        )
    }

    private fun key(series: RecurringSeries): Pair<String, RecurringKind> = series.payeeId to series.kind

    private fun name(c: ReviewContext, series: RecurringSeries): String =
        c.payeeName(series.payeeId, series.payeeName) ?: series.payeeId
}

/** Rule 5: the goals Plan ranks first, at the month's end, with what went in during it. */
internal object GoalFacts {

    private const val MAX_GOALS = 2

    /** Plan's order: higher priority first, then the nearer date. */
    private val PLAN_ORDER = compareByDescending<Goal> { it.priority }.thenBy { it.targetDate }.thenBy { it.id }

    private class Shown(val goal: Goal, val progress: GoalProgress, val saved: Money, val added: Money)

    fun goals(c: ReviewContext): ReviewFact? {
        val shown = shown(c)
        val top = shown.firstOrNull() ?: return null
        val text = c.text
        val (pill, tone) = statusPill(top.progress)
        val pct = ReviewText.percent(top.saved, top.goal.target)
        return ReviewFact(
            kind = FactKind.GOALS,
            title = "Goals",
            headline = top.goal.name,
            caption = "${ofTarget(c, top)} saved" + pct?.let { " ($it%)" }.orEmpty(),
            lines = shown.map { FactLine(it.goal.name, ofTarget(c, it)) } +
                FactLine("Added in ${c.name}", text.money(top.added)),
            pill = pill,
            tone = tone,
            sentence = shown.joinToString(" ") { goal ->
                val share = ReviewText.percent(goal.saved, goal.goal.target)?.let { " ($it%)" }.orEmpty()
                "Your ${goal.goal.name} goal has ${ofTarget(c, goal)}$share, ${added(c, goal.added)}."
            },
        )
    }

    /** Goals set up by the month's end whose progress is known, in Plan's order. */
    private fun shown(c: ReviewContext): List<Shown> {
        val engine = GoalEngine(c.snapshot)
        val end = c.month.endInclusive
        val dayBefore = c.month.start.minus(1, DateTimeUnit.DAY)
        val anchors = c.ledger.balanceAnchors
        return c.ledger.goals.filter { goal -> goal.createdOn?.let { it <= end } ?: true }
            .sortedWith(PLAN_ORDER)
            .mapNotNull { goal ->
                // The engine adds up every contribution it is given: give it only those made by the day.
                val atEnd = engine.progress(goal, upTo(c.contributions, end), end, anchors)
                val atStart = engine.progress(goal, upTo(c.contributions, dayBefore), dayBefore, anchors)
                atEnd.saved?.let { saved ->
                    Shown(goal, atEnd, saved, saved - (atStart.saved ?: Money.zero(saved.currency)))
                }
            }
            .take(MAX_GOALS)
    }

    private fun upTo(contributions: List<GoalContribution>, day: LocalDate) = contributions.filter { it.date <= day }

    private fun ofTarget(c: ReviewContext, shown: Shown): String =
        "${c.text.money(shown.saved)} of ${c.text.money(shown.goal.target)}"

    private fun added(c: ReviewContext, added: Money): String = when {
        added.isZero -> "with nothing added in ${c.name}"
        added.isNegative -> "with ${c.text.money(-added)} taken out in ${c.name}"
        else -> "with ${c.text.money(added)} added in ${c.name}"
    }

    private fun statusPill(progress: GoalProgress): Pair<String?, FactTone> = when (progress.status) {
        GoalStatus.DONE -> "Reached" to FactTone.GOOD
        GoalStatus.ON_TRACK -> "On track" to FactTone.GOOD
        GoalStatus.BEHIND -> "Behind" to FactTone.WATCH
        GoalStatus.NO_PACE, GoalStatus.UNKNOWN -> null to FactTone.NOTE
    }
}

/** Rules 6 and 7: refunds still waiting, and safe-to-spend across the month. */
internal object WaitingFacts {

    private const val MAX_LINES = 4

    fun refundsPending(c: ReviewContext): ReviewFact? {
        val items = MoneyWaitingEngine(c.snapshot).pendingRefunds(c.ledger.today).items
            .filter { it.failedOn <= c.month.endInclusive }
        val oldest = items.firstOrNull() ?: return null
        val text = c.text
        val total = items.mapNotNull { it.homeAmount }.sum(c.home)
        val sentence = if (items.size == 1) {
            val to = c.payeeName(oldest.payeeId, oldest.payeeName)?.let { " to $it" }.orEmpty()
            "${text.money(oldest.amount)} from a failed payment$to on ${text.date(oldest.failedOn)} " +
                "hasn't come back yet."
        } else {
            "${text.money(total)} from ${text.count(items.size, "failed payment")} hasn't come back yet; " +
                "the oldest is from ${text.date(oldest.failedOn)}."
        }
        return ReviewFact(
            kind = FactKind.REFUNDS_PENDING,
            title = "Waiting for refunds",
            headline = text.money(total),
            caption = "${text.count(items.size, "failed payment")} not refunded yet",
            lines = items.take(MAX_LINES).map { item ->
                val who = c.payeeName(item.payeeId, item.payeeName) ?: "Failed payment"
                FactLine("$who, ${text.date(item.failedOn)}", text.money(item.amount))
            },
            pill = "Waiting",
            tone = FactTone.WATCH,
            sentence = sentence,
        )
    }

    /**
     * Safe-to-spend on the month's first day and on the next month's first day: the same point of
     * a monthly pay cycle, where the month's last day (often the eve of payday) would spread the
     * whole balance over one day.
     */
    fun safeToSpend(c: ReviewContext): ReviewFact? {
        val engine = SafeToSpendEngine(c.snapshot)
        val start = c.month.start
        val end = c.month.dayAfter
        val first = engine.today(start, c.ledger.payday, c.ledger.balanceAnchors) as? SafeToSpend.Available
        val last = engine.today(end, c.ledger.payday, c.ledger.balanceAnchors) as? SafeToSpend.Available
        if (first == null || last == null) return null
        val text = c.text
        val from = "${text.money(first.perDay)} a day"
        val to = "${text.money(last.perDay)} a day"
        val moved = "Safe to spend went from $from on ${text.date(start)} to $to on ${text.date(end)}."
        val (sentence, pill, tone) = when {
            first.perDay == last.perDay ->
                Triple("Safe to spend was $to on both ${text.date(start)} and ${text.date(end)}.", null, FactTone.NOTE)

            last.perDay > first.perDay -> Triple(moved, "Up", FactTone.GOOD)

            else -> Triple(moved, "Down", FactTone.NOTE)
        }
        return ReviewFact(
            kind = FactKind.SAFE_TO_SPEND,
            title = "Safe to spend",
            headline = to,
            caption = "On ${text.date(end)}, from $from on ${text.date(start)}",
            lines = listOf(
                FactLine(text.date(start), text.money(first.perDay)),
                FactLine(text.date(end), text.money(last.perDay)),
            ),
            pill = pill,
            tone = tone,
            sentence = sentence,
        )
    }
}
