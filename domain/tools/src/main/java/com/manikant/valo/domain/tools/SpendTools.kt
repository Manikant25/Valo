package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.domain.engines.CoverageEngine
import com.manikant.valo.domain.engines.CutSimulator
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.SpendEngine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** `get_total_spend`, `compare_periods` and `simulate_cut`: the *Spent* and *Cash flow* views. */
internal class SpendTools(private val ledger: ToolLedger, private val scope: ToolScope, private val text: ResultText) {

    private val home = ledger.snapshot.homeCurrency

    fun totalSpend(call: ValidCall): JsonObject {
        val spec = call.range()
        val range = scope.resolve(spec) ?: return rangeUnavailable(spec)
        val filter = call.filter()
        val filtered = scope.filtered(filter)
        return buildJsonObject {
            put("range", RangeWire.encode(spec))
            put("period", text.period(range))
            when (call.view()) {
                ToolView.SPENT -> {
                    spent(filtered, range, call.groupBy())
                    filter?.let { spentIn(it, filtered, range) }
                }

                ToolView.CASH_FLOW -> cashFlow(filtered, range)
            }
            // Coverage is about the whole ledger: a filtered total says nothing about missing cash.
            if (filter == null) {
                val coverage = CoverageEngine(ledger.snapshot).coverage(range, ledger.balanceAnchors)
                put("coverage_pct", coverage.percent)
            }
        }
    }

    private fun JsonObjectBuilder.spent(filtered: LedgerSnapshot, range: DateRange, groupBy: GroupBy?) {
        val view = SpendEngine(filtered).spent(range)
        put("view", ToolView.SPENT.wire)
        put("total", text.money(view.total))
        put("transaction_count", view.transactionCount)
        notConverted(NOT_CONVERTED, view.notConverted, text)
        // Refunds of purchases before the range lower its total, even below zero (#243 QA-07).
        view.earlierRefunds?.let { put(EARLIER_REFUNDS, text.money(it)) }
        if (groupBy != null) breakdown(groupBy.wire, breakdown(filtered, range, groupBy))
    }

    /**
     * A total filtered to one foreign currency says so, with what was spent in it (#234): given
     * only "total" in the home currency, the model answered "how much in euros" with "not
     * available". [ToolView.SPENT]'s total is converted; this one is the amounts as spent.
     */
    private fun JsonObjectBuilder.spentIn(filter: ToolFilter, filtered: LedgerSnapshot, range: DateRange) {
        val currency = filter.currencies.singleOrNull()?.let(Currency::forCode)?.takeIf { it != home } ?: return
        put("spent_in", currency.code)
        put("total_in_currency", text.money(SpendEngine(filtered.copy(homeCurrency = currency)).spent(range).total))
    }

    private fun JsonObjectBuilder.cashFlow(filtered: LedgerSnapshot, range: DateRange) {
        val view = SpendEngine(filtered).cashFlow(range)
        put("view", ToolView.CASH_FLOW.wire)
        put("money_in", text.money(view.moneyIn))
        put("money_out", text.money(view.moneyOut))
        put("net", text.money(view.net))
        put("transaction_count", view.transactionCount)
        notConverted("not_converted_in", view.notConvertedIn, text)
        notConverted("not_converted_out", view.notConvertedOut, text)
    }

    /** Group → spent, largest first. */
    private fun breakdown(filtered: LedgerSnapshot, range: DateRange, groupBy: GroupBy): List<Pair<String, Money>> {
        val groups: Map<String, Money> = when (groupBy) {
            GroupBy.CATEGORY -> SpendEngine(filtered).spent(range).byCategory
            GroupBy.INSTRUMENT -> SpendEngine(filtered).spent(range).byInstrument.mapKeys { text.instrument(it.key) }
            GroupBy.CHANNEL -> SpendEngine(filtered).spent(range).byChannel.mapKeys { ToolChannel.of(it.key).wire }
            GroupBy.MERCHANT -> spentPer(filtered, range) { text.payee(it) ?: UNKNOWN }
            GroupBy.CURRENCY -> spentPer(filtered, range) { it.amount.currency.code }
        }
        return groups.filterValues {
            !it.isZero
        }.toList().sortedWith(compareByDescending<Pair<String, Money>> { it.second }.thenBy { it.first })
    }

    /** Spent per group, each group's total from the engine itself so refunds and conversion follow its rules. */
    private fun spentPer(filtered: LedgerSnapshot, range: DateRange, key: (Transaction) -> String): Map<String, Money> =
        filtered.within(range).groupBy(key).mapValues { (_, txns) ->
            val ids = txns.map { it.id }.toSet()
            SpendEngine(filtered.copy(transactions = filtered.transactions.filter { it.id in ids })).spent(range).total
        }

    /** The largest [MAX_ITEMS] groups, and the rest together as "others". */
    private fun JsonObjectBuilder.breakdown(key: String, groups: List<Pair<String, Money>>) {
        val shown = groups.take(MAX_ITEMS)
        val rest = groups.drop(MAX_ITEMS).map { it.second }
        putJsonArray("by_$key") {
            shown.forEach { (name, amount) ->
                addJsonObject {
                    put("name", name)
                    put("amount", text.money(amount))
                }
            }
            if (rest.isNotEmpty()) {
                addJsonObject {
                    put("name", "${rest.size} others")
                    put("amount", text.money(rest.sum(home)))
                }
            }
        }
    }

    fun comparePeriods(call: ValidCall): JsonObject {
        val namedA = call.range("range_a")
        val namedB = call.range("range_b")
        val rangeA = scope.resolve(namedA)
        val rangeB = scope.resolve(namedB)
        if (rangeA == null || rangeB == null) return rangeUnavailable(if (rangeA == null) namedA else namedB)
        val filtered = scope.filtered(call.filter())
        val view = call.view()
        val (a, leftOutA) = total(filtered, rangeA, view)
        val (b, leftOutB) = total(filtered, rangeB, view)
        val change = a - b
        return buildJsonObject {
            put("view", view.wire)
            put("range_a", RangeWire.encode(namedA))
            put("period_a", text.period(rangeA))
            put("total_a", text.money(a))
            put("range_b", RangeWire.encode(namedB))
            put("period_b", text.period(rangeB))
            put("total_b", text.money(b))
            put("change", changeText(change, text.percent(change, b)))
            // The change is between what converted; what didn't is said, never guessed at.
            notConverted("not_converted_a", leftOutA, text)
            notConverted("not_converted_b", leftOutB, text)
            // A period still running isn't comparable day for day with a finished one.
            if (rangeA.days != rangeB.days) {
                put("days_a", rangeA.days)
                put("days_b", rangeB.days)
            }
        }
    }

    /** The range's total in the home currency, and what it left out for want of a rate. */
    private fun total(filtered: LedgerSnapshot, range: DateRange, view: ToolView): Pair<Money, List<Money>> =
        when (view) {
            ToolView.SPENT -> SpendEngine(filtered).spent(range).let { it.total to it.notConverted }
            ToolView.CASH_FLOW -> SpendEngine(filtered).cashFlow(range).let { it.moneyOut to it.notConvertedOut }
        }

    private fun changeText(change: Money, percent: Long?): String {
        val magnitude = if (change.isNegative) -change else change
        val pct = percent?.let { " (${kotlin.math.abs(it)}%)" }.orEmpty()
        return when {
            change.isZero -> "the same"
            change.isNegative -> "${text.money(magnitude)} less$pct"
            else -> "${text.money(magnitude)} more$pct"
        }
    }

    /**
     * What cutting the filtered spending by `percent` saves a month, from the last 90 days
     * ([CutSimulator], which the goal screens use too). Goal dates need the user's goals, which
     * the tools don't read yet.
     */
    fun simulateCut(call: ValidCall): JsonObject {
        val range = checkNotNull(scope.resolve(NamedRange.LAST_90_DAYS))
        val filter = call.filter()
        val filtered = scope.filtered(filter)
        val percent = checkNotNull(call.long("percent"))
        val cut = CutSimulator(filtered).simulate(range, percent)
        return buildJsonObject {
            put("based_on", "the last 90 days")
            put("spent_in_90_days", text.money(cut.spent))
            put("cut_percent", cut.percent)
            put("monthly_saving", text.money(cut.monthlySaving))
            RegularPaymentCut.of(ledger, filter, filtered)?.put(this, percent, text)
            // Without the second half, the model answered "goal dates aren't tracked" and left out
            // the saving the question asked for (#165).
            if (call.has("goal_id")) put("goal", CUT_GOAL_NOTE)
        }
    }

    private companion object {
        const val UNKNOWN = "unknown"
        const val NOT_CONVERTED = "not_converted"

        /** Refunds in a spend total whose purchases came before its range (#243 QA-07). */
        const val EARLIER_REFUNDS = "refunds_of_earlier_purchases"
        const val CUT_GOAL_NOTE = "Goal dates aren't tracked yet; the monthly saving is what this cut adds to it."
    }
}
