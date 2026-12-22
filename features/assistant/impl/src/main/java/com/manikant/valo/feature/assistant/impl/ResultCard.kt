package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.MoneyParser
import com.manikant.valo.core.ui.money.MoneyChannel
import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.domain.tools.ToolSchemas
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * The result card under an answer (K-01): the figures of the tool result the answer was built
 * from, drawn instead of left in prose. A card only ever shows **its own answer's** tool results,
 * and every figure on it is the result's own display string, copied as is: the card can't show an
 * amount no tool gave. Amounts are read back into numbers only to size bars and to tell which way
 * a change went, never to show.
 */
internal sealed interface ResultCard {

    /** `get_total_spend`, *Spent* view: the total, its breakdown if grouped, and the coverage. */
    data class Spend(
        val period: String,
        val total: Shown,
        val transactions: Int?,
        val coveragePercent: Int?,
        /** Set when the answer filtered the spending (categories, merchants…): the total isn't everything. */
        val filtered: Boolean,
        val rows: List<Row>,
    ) : ResultCard

    /** `get_total_spend`, *Cash flow* view: what left the accounts, what came in, and the difference. */
    data class CashFlow(
        val period: String,
        val moneyOut: Shown,
        val moneyIn: Shown,
        val net: Shown,
        val transactions: Int?,
        val coveragePercent: Int?,
    ) : ResultCard

    /** `compare_periods`: the two totals as bars, and the change. */
    data class Comparison(
        val cashFlow: Boolean,
        val a: Period,
        val b: Period,
        val change: String,
        val direction: Direction,
        /** Days in each period when they differ (a month still running against a whole one). */
        val days: Pair<Int, Int>?,
        val filtered: Boolean,
    ) : ResultCard

    /** One period of a [Comparison]: [fraction] is its bar's length against the larger total. */
    data class Period(val label: String, val total: Shown, val fraction: Float)

    enum class Direction { LESS, MORE, SAME }

    /** One line of a breakdown: its label, amount and bar length against the largest line. */
    data class Row(val label: RowLabel, val amount: Shown, val fraction: Float)

    /** What a breakdown line is called; the card turns it into words. */
    sealed interface RowLabel {
        data class Category(val id: String) : RowLabel

        data class Channel(val channel: MoneyChannel) : RowLabel

        /** A merchant, an account or a currency: the result's own name. */
        data class Name(val text: String) : RowLabel

        /** The lines past the first few, added together by the tool. */
        data class Others(val count: Int) : RowLabel
    }

    /** An amount as the tool wrote it, with its currency for privacy masking and speech. */
    data class Shown(val text: String, val currency: Currency?) {
        /** The amount, read back for bar lengths; null when it doesn't parse. */
        val minor: Long? get() = currency?.let { MoneyParser.parse(text, it)?.minor }
    }

    companion object {
        /**
         * The card for an answer's [runs]: the last one that ran a tool with a card and has
         * figures. Null when none does (no tool, a rejected call, "no payday yet"…).
         */
        fun of(runs: List<ToolOutcome>): ResultCard? = runs.asReversed()
            .filterIsInstance<ToolOutcome.Done>()
            .filterNot { it.json.containsKey(UNAVAILABLE) }
            .firstNotNullOfOrNull { card(it) }

        private fun card(run: ToolOutcome.Done): ResultCard? {
            val json = run.json
            val currency = json.text("currency")?.let { runCatching { Currency.of(it) }.getOrNull() }
            val filtered = run.call.args["filter"] is JsonObject
            return when (run.call.name) {
                ToolSchemas.GET_TOTAL_SPEND -> if (json.text("view") == CASH_FLOW) {
                    cashFlow(json, currency)
                } else {
                    spend(json, currency, filtered)
                }

                ToolSchemas.COMPARE_PERIODS -> comparison(json, currency, filtered)

                else -> null
            }
        }

        private fun spend(json: JsonObject, currency: Currency?, filtered: Boolean): Spend? {
            val total = json.text("total") ?: return null
            val group = json.keys.firstOrNull { it.startsWith(BY) }
            val lines = (json[group] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { line ->
                val name = line.text("name") ?: return@mapNotNull null
                val amount = line.text("amount") ?: return@mapNotNull null
                label(group?.removePrefix(BY), name) to Shown(amount, currency)
            }
            return Spend(
                period = json.text("period").orEmpty(),
                total = Shown(total, currency),
                transactions = json.int("transaction_count"),
                coveragePercent = json.int("coverage_pct"),
                filtered = filtered,
                rows = rows(lines),
            )
        }

        private fun cashFlow(json: JsonObject, currency: Currency?): CashFlow? {
            val out = json.text("money_out")
            val moneyIn = json.text("money_in")
            val net = json.text("net")
            if (out == null || moneyIn == null || net == null) return null
            return CashFlow(
                period = json.text("period").orEmpty(),
                moneyOut = Shown(out, currency),
                moneyIn = Shown(moneyIn, currency),
                net = Shown(net, currency),
                transactions = json.int("transaction_count"),
                coveragePercent = json.int("coverage_pct"),
            )
        }

        private fun comparison(json: JsonObject, currency: Currency?, filtered: Boolean): Comparison? {
            val totalA = json.text("total_a")
            val totalB = json.text("total_b")
            val change = json.text("change")
            if (totalA == null || totalB == null || change == null) return null
            val a = Shown(totalA, currency)
            val b = Shown(totalB, currency)
            val minorA = a.minor
            val minorB = b.minor
            val largest = maxOf(minorA ?: 0L, minorB ?: 0L)
            val direction = when {
                minorA == null || minorB == null -> Direction.SAME
                minorA < minorB -> Direction.LESS
                minorA > minorB -> Direction.MORE
                else -> Direction.SAME
            }
            val daysA = json.int("days_a")
            val daysB = json.int("days_b")
            return Comparison(
                cashFlow = json.text("view") == CASH_FLOW,
                a = Period(json.text("period_a").orEmpty(), a, fraction(minorA, largest)),
                b = Period(json.text("period_b").orEmpty(), b, fraction(minorB, largest)),
                change = change,
                direction = direction,
                days = if (daysA != null && daysB != null && daysA != daysB) daysA to daysB else null,
                filtered = filtered,
            )
        }

        private fun rows(lines: List<Pair<RowLabel, Shown>>): List<Row> {
            val largest = lines.mapNotNull { it.second.minor }.maxOrNull() ?: 0L
            return lines.map { (label, amount) -> Row(label, amount, fraction(amount.minor, largest)) }
        }

        private fun label(group: String?, name: String): RowLabel {
            OTHERS.matchEntire(name)?.let { return RowLabel.Others(it.groupValues[1].toInt()) }
            return when (group) {
                "category" -> RowLabel.Category(name)
                "channel" -> CHANNELS[name]?.let { RowLabel.Channel(it) } ?: RowLabel.Name(name)
                else -> RowLabel.Name(name)
            }
        }

        private fun fraction(minor: Long?, largest: Long): Float =
            if (minor == null || largest <= 0L) 0f else (minor.toDouble() / largest).toFloat().coerceIn(0f, 1f)

        /** The tools' channel names → the money map's channels. */
        private val CHANNELS = mapOf(
            "credit_card" to MoneyChannel.Card,
            "account" to MoneyChannel.Upi,
            "debit_card" to MoneyChannel.Debit,
            "stored_value" to MoneyChannel.Wallet,
            "bnpl" to MoneyChannel.Bnpl,
            "cash" to MoneyChannel.Cash,
        )

        private val OTHERS = Regex("""(\d+) others""")
        private const val BY = "by_"
        private const val CASH_FLOW = "cash_flow"
        private const val UNAVAILABLE = "unavailable"
    }
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
