package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.MoneyParser
import com.manikant.valo.core.ui.money.MoneyChannel
import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.domain.tools.ToolSchemas
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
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
        /** Spending with no exchange rate, left out of [total], as the result wrote it ("₹8,500, $10"). */
        val notConverted: Shown? = null,
        /** Refunds of purchases before the period, which lower [total] (even below zero, #243 QA-07). */
        val earlierRefunds: Shown? = null,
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

    /** `get_owed`: what is owed in all, and each card's or BNPL account's line. */
    data class Owed(
        val total: Shown,
        val creditBalance: Shown?,
        val accounts: List<OwedAccount>,
        /** Owed with no exchange rate, left out of [total], as the result wrote it. */
        val notConverted: Shown? = null,
    ) : ResultCard

    data class OwedAccount(
        val name: String,
        val owed: Shown,
        val creditBalance: Shown?,
        val billUnpaid: Shown?,
        val dueDate: String?,
        val overdue: Boolean,
        val estimated: Boolean,
        /** No statement yet and the captured transactions come out in credit: [owed] is not an amount. */
        val notKnown: Boolean = false,
    )

    /** `get_upcoming_dues`: what is still to pay in the period, by date. */
    data class Dues(
        val period: String,
        val openCount: Int,
        val openTotal: Shown,
        val paidCount: Int,
        val items: List<Due>,
        val more: Int,
    ) : ResultCard

    data class Due(
        val label: String,
        val kind: String,
        val date: String,
        val amount: Shown,
        val partlyPaid: Boolean,
        val overdue: Boolean,
        val estimated: Boolean,
    )

    /** `get_safe_to_spend`: a day's allowance until payday, and the sum behind it. */
    data class SafeToSpend(
        val perDay: Shown,
        val available: Shown,
        val daysLeft: Int?,
        val payday: String,
        val held: Shown,
        val cardBills: Shown,
        val otherBills: Shown,
        val shortfall: Shown?,
        val someBalancesUnknown: Boolean,
        /** Kept back for the goals this pay period, and the safety buffer (#243 QA-16); `null` when none. */
        val goalSavings: Shown? = null,
        val buffer: Shown? = null,
    ) : ResultCard

    /**
     * `check_affordability`: whether the price fits, and what is left after it. Only the
     * figures after the purchase are shown, so the card can't be read as "before".
     */
    data class Affordability(
        val price: Shown,
        val priceInHome: Shown?,
        val affordable: Boolean,
        val leftAfter: Shown,
        val perDayAfter: Shown,
        val daysLeft: Int?,
        /** What was free before the purchase: only the length of the card's bar, never shown. */
        val availableBefore: Shown? = null,
    ) : ResultCard

    /** `get_recurring`: what repeats, its price, how often and when next. */
    data class Recurring(val activeCount: Int, val items: List<Repeat>, val more: Int) : ResultCard

    data class Repeat(
        val name: String,
        val kind: String,
        val every: String?,
        val amount: Shown,
        val varies: Boolean,
        val next: String?,
        val priceRise: String?,
    )

    /** `get_pending_refunds`: failed payments whose money hasn't come back yet. */
    data class Refunds(val count: Int, val total: Shown, val items: List<Waiting>) : ResultCard

    data class Waiting(
        val payee: String?,
        val amount: Shown,
        val failedOn: String,
        val daysWaiting: Int?,
        val instrument: String?,
    )

    /** `list_transactions`: the matching payments, newest first. */
    data class Transactions(val period: String, val matching: Int, val rows: List<Txn>) : ResultCard

    data class Txn(
        val date: String,
        val amount: Shown,
        val payee: String?,
        val category: String?,
        val kind: String,
        val instrument: String?,
    )

    /** `get_avoidable_costs`: fees and interest that could have been avoided. */
    data class AvoidableCosts(val period: String, val total: Shown, val byType: List<Row>) : ResultCard

    /** `get_unexplained_outflows`: money put into cash, wallets or UPI Lite that wasn't logged. */
    data class Unexplained(val period: String, val total: Shown, val coveragePercent: Int?, val items: List<Gap>) :
        ResultCard

    data class Gap(
        val instrument: String,
        val putIn: Shown,
        val logged: Shown,
        val unexplained: Shown,
        val estimated: Boolean,
    )

    /** `explain_balance_change`: what came in, what went out and on what. */
    data class BalanceChange(
        val period: String,
        val instrument: String?,
        val moneyIn: Shown,
        val moneyOut: Shown,
        val outByKind: List<Row>,
    ) : ResultCard

    /** `simulate_cut`: what cutting some spending by a share saves a month. */
    data class Cut(val percent: Int?, val monthlySaving: Shown, val spentIn90Days: Shown) : ResultCard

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

        /** A kind of money movement or charge, as the tool names it ("card_bill_payment", "late_fee"). */
        data class Kind(val kind: String) : RowLabel
    }

    /** An amount as the tool wrote it, with its currency for privacy masking and speech. */
    data class Shown(val text: String, val currency: Currency?) {
        /** The amount, read back for bar lengths; null when it doesn't parse. */
        val minor: Long? get() = currency?.let { MoneyParser.parse(text, it)?.minor }
    }

    companion object {
        /**
         * The card for an answer's [runs]: the last one that ran a tool with a card and has
         * figures. Null when none does (no tool, a rejected call, "no payday yet"…), and for a
         * breakdown over several periods ([severalPeriods]): its table already shows every
         * column, and a card of the last one alone would read as the whole answer.
         */
        fun of(runs: List<ToolOutcome>): ResultCard? = if (severalPeriods(runs)) {
            null
        } else {
            runs.asReversed()
                .filterIsInstance<ToolOutcome.Done>()
                .filterNot { it.json.containsKey(UNAVAILABLE) }
                .firstNotNullOfOrNull { card(it) }
        }

        /** Grouped spending for more than one range: a side-by-side or month-by-month table (#274). */
        private fun severalPeriods(runs: List<ToolOutcome>): Boolean = runs.filterIsInstance<ToolOutcome.Done>()
            .filter { it.call.name == ToolSchemas.GET_TOTAL_SPEND && it.call.args["group_by"] != null }
            .map { it.call.args["range"] }
            .distinct().size > 1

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

                else -> MoneyCards.read(run.call.name, json, currency)
                    ?: FindingCards.read(run.call.name, json, currency)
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
                // Several currencies in one string: shown as written, never read back into a number.
                notConverted = json.text(NOT_CONVERTED)?.let { Shown(it, null) },
                earlierRefunds = json.text(EARLIER_REFUNDS)?.let { Shown(it, currency) },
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

        internal fun rows(lines: List<Pair<RowLabel, Shown>>): List<Row> {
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

        internal fun fraction(minor: Long?, largest: Long): Float =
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
        internal const val NOT_CONVERTED = "not_converted"

        /** `:domain:tools` SpendTools: refunds in a total whose purchases came before its range. */
        internal const val EARLIER_REFUNDS = "refunds_of_earlier_purchases"
    }
}

private fun JsonObject.text(key: String): String? = cardText(key)

private fun JsonObject.int(key: String): Int? = cardInt(key)

/** A result's string field; null when missing or not a string. */
internal fun JsonObject.cardText(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonObject.cardInt(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

internal fun JsonObject.cardFlag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

internal fun JsonObject.cardObjects(key: String): List<JsonObject> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
