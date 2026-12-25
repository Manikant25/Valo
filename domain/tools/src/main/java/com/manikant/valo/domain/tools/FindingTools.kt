package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.domain.engines.Cadence
import com.manikant.valo.domain.engines.CostType
import com.manikant.valo.domain.engines.CoverageEngine
import com.manikant.valo.domain.engines.MoneyWaitingEngine
import com.manikant.valo.domain.engines.RecurringEngine
import com.manikant.valo.domain.engines.RecurringSeries
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * `get_recurring`, `get_pending_refunds`, `get_avoidable_costs`, `get_unexplained_outflows` and
 * `get_goal_status`: what the engines found in the ledger.
 */
internal class FindingTools(
    private val ledger: ToolLedger,
    private val scope: ToolScope,
    private val text: ResultText,
) {

    private val snapshot = ledger.snapshot
    private val today = ledger.today

    fun recurring(): JsonObject {
        val active = RecurringEngine(snapshot).recurring(today).active
        return buildJsonObject {
            put("active_count", active.size)
            putJsonArray("payments") { active.take(MAX_ITEMS).forEach { addJsonObject { series(it) } } }
            if (active.size > MAX_ITEMS) put("more", active.size - MAX_ITEMS)
        }
    }

    private fun JsonObjectBuilder.series(series: RecurringSeries) {
        put("name", ledger.names[series.payeeId] ?: series.payeeName)
        put("kind", series.kind.name.lowercase())
        put("every", every(series.cadence))
        put("amount", text.money(series.expectedAmount))
        if (!series.fixedPrice) put("amount_varies", true)
        series.nextExpected?.let { put("next", text.date(it)) }
        series.latestIncrease?.let { change ->
            put("price_rise", "${text.money(change.from)} to ${text.money(change.to)} on ${text.date(change.on)}")
        }
    }

    private fun every(cadence: Cadence): String = when (cadence) {
        is Cadence.Months -> if (cadence.months == 1) "month" else "${cadence.months} months"
        is Cadence.Days -> if (cadence.days == DAYS_IN_WEEK) "week" else "${cadence.days} days"
    }

    fun pendingRefunds(): JsonObject {
        val view = MoneyWaitingEngine(snapshot).pendingRefunds(today)
        return buildJsonObject {
            put("count", view.items.size)
            put("total", text.money(view.total))
            putJsonArray("waiting") {
                view.items.take(MAX_ITEMS).forEach { item ->
                    addJsonObject {
                        item.payeeName?.let { put("payee", it) }
                        put("amount", text.money(item.amount))
                        put("failed_on", text.date(item.failedOn))
                        put("days_waiting", item.daysWaiting)
                        put("instrument", text.instrument(item.instrumentId))
                    }
                }
            }
        }
    }

    /**
     * [asked]: the cost type the question names ("markup fees"), whose own total leads the result
     * as `asked_total`. Given only every cost's total and the rows, the model answered a question
     * about markup with the total of all costs (#234).
     */
    fun avoidableCosts(call: ValidCall, asked: CostType? = null): JsonObject {
        val named = call.range()
        val range = scope.resolve(named) ?: return rangeUnavailable(named)
        val view = MoneyWaitingEngine(snapshot).avoidableCosts(range)
        return buildJsonObject {
            put("period", text.period(range))
            asked?.let { type ->
                put("asked_type", costName(type))
                put("asked_total", text.money(view.byType[type] ?: Money.zero(snapshot.homeCurrency)))
            }
            put("total", text.money(view.total))
            putJsonArray("by_type") {
                view.byType.entries.sortedByDescending { it.value }.forEach { (type, amount) ->
                    addJsonObject {
                        put("type", costName(type))
                        put("amount", text.money(amount))
                    }
                }
            }
            putJsonArray("largest") {
                view.items.sortedByDescending { it.homeAmount ?: it.amount }.take(MAX_ITEMS).forEach { cost ->
                    addJsonObject {
                        put("type", costName(cost.type))
                        put("amount", text.money(cost.amount))
                        put("date", text.date(cost.date))
                        cost.label?.let { put("label", it) }
                        put("instrument", text.instrument(cost.instrumentId))
                    }
                }
            }
        }
    }

    /** Cash, wallet and stored-value money spent on nobody knows what, and how much of the range is covered. */
    fun unexplainedOutflows(call: ValidCall): JsonObject {
        val named = call.range()
        val range = scope.resolve(named) ?: return rangeUnavailable(named)
        val report = CoverageEngine(snapshot).coverage(range, ledger.balanceAnchors)
        val gaps = report.outflows.filter { !it.unexplained.isZero }.sortedByDescending { it.unexplained }
        return buildJsonObject {
            put("period", text.period(range))
            put("coverage_pct", report.percent)
            put("unexplained_total", text.money(report.unexplained))
            // Spending with no exchange rate isn't accounted for either: coverage_pct counts it.
            notConverted("not_converted", report.notConverted, text)
            putJsonArray("outflows") {
                gaps.forEach { gap ->
                    addJsonObject {
                        put("instrument", text.instrument(gap.instrumentId))
                        put("put_in", text.money(gap.loaded))
                        put("logged", text.money(gap.logged))
                        put("unexplained", text.money(gap.unexplained))
                        if (!gap.exact) put("estimated", true)
                    }
                }
            }
        }
    }

    /** Goal progress needs goal tracking (S6), so this says which goals exist and that progress isn't known yet. */
    fun goalStatus(call: ValidCall): JsonObject {
        val goals = ledger.goals.filter { goal -> call.stringOrNull("goal_id")?.let { it == goal.id } ?: true }
        if (goals.isEmpty()) return unavailable("no_goals", "No savings goals are set up yet.")
        return buildJsonObject {
            put("unavailable", "goal_progress")
            put("message", "Goal progress isn't tracked yet.")
            putJsonArray("goals") {
                goals.forEach { goal ->
                    addJsonObject {
                        put("name", goal.name)
                        put("target", text.money(goal.target))
                        put("target_date", text.date(goal.targetDate))
                    }
                }
            }
        }
    }

    private companion object {
        const val DAYS_IN_WEEK = 7
    }
}

/**
 * A cost type as words, the way a question names it: "foreign currency markup", not
 * `fx_markup`. Given the key, the model answered "how much have markup fees cost me" with the
 * total of every cost (#234), and a key is never something to say.
 */
internal fun costName(type: CostType): String = when (type) {
    CostType.INTEREST -> "interest"
    CostType.LATE_FEE -> "late fee"
    CostType.FX_MARKUP -> "foreign currency markup"
    CostType.CONVENIENCE_FEE -> "convenience fee"
    CostType.CARD_FEE -> "card fee"
    CostType.BANK_FEE -> "bank fee"
}
