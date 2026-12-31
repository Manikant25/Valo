package com.manikant.valo.domain.tools

import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.RangeSpec
import com.manikant.valo.domain.ledger.merchant.BillKinds
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What running a call gave: a result for the model, or the arguments' problems for its one retry. */
sealed interface ToolOutcome {
    val call: ToolCall

    /** The JSON the model reads next (and the grounding checker matches the answer against). */
    val json: JsonObject

    /** The tool ran. A result with an `unavailable` key says why it has no numbers (no payday yet, …). */
    data class Done(override val call: ToolCall, override val json: JsonObject) : ToolOutcome

    /** The arguments were invalid; nothing ran. */
    data class Rejected(override val call: ToolCall, val error: InvalidCall) : ToolOutcome {
        override val json: JsonObject get() = error.toJson()
    }
}

/**
 * Runs the assistant's tool calls on the S3 engines (PROJECT §7, `ToolExecutor`): validates the
 * arguments ([ToolArgsValidator]), resolves ranges and filters ([ToolScope]), and returns each
 * result as JSON with display strings in the user's style. Kotlin does all the arithmetic; the
 * model only copies the strings.
 *
 * Every total is in the ledger's home currency (`currency` in each result); amounts with no known
 * exchange rate are left out by the engines and said in `not_converted` (`not_converted_in`,
 * `_out`, `_a`, `_b`), each in its own currency, so an answer can say what it left out.
 *
 * Pure and synchronous: one executor per question, over that question's [ToolLedger].
 */
class ToolExecutor(
    private val ledger: ToolLedger,
    /** The question's fuzzy terms, which set the filter of a call that takes one. */
    private val terms: QuestionTerms = QuestionTerms.NONE,
    /** The periods the question asked for, which set the range of a call that looks back (#270). */
    private val period: QuestionPeriod = QuestionPeriod.NONE,
    /** What the question asks for besides period and terms, which may make a spend call a `query_money` one. */
    private val intent: QuestionIntent = QuestionIntent.NONE,
) {

    private val validator = ToolArgsValidator(
        instruments = ledger.snapshot.instruments.map { it.id }.toSet(),
        goals = ledger.goals.map { it.id }.toSet(),
        categories = ledger.categories(),
    )
    private val scope = ToolScope(ledger)
    private val text = ResultText(ledger)
    private val spend = SpendTools(ledger, scope, text)
    private val money = MoneyTools(ledger, scope, text)
    private val findings = FindingTools(ledger, scope, text)
    private val list = ListTool(ledger, scope, text)
    private val balanceChange = BalanceChangeTool(ledger, scope, text)
    private val queries = QueryTool(ledger, scope, text, terms)

    private val normalizer = ToolCallNormalizer(ledger.snapshot.instruments.map { it.id }.toSet(), ledger.categories())

    /**
     * Runs [call] after fixing the model's small slips ([ToolCallNormalizer]), setting its filter
     * from the question's terms ([QuestionTerms.apply]) and its range from the question's period
     * ([QuestionPeriod.apply]); the outcome holds the call as run.
     *
     * Every result of a call over a range says the days it covered (`period`); with a question
     * period it also says the words it answers (`asked`) and the filter it used, and a range that
     * starts before the ledger's first record says so (`records_from`). A range that ends before
     * the first record has nothing to add up: its result is `unavailable` instead of a zero.
     */
    fun execute(call: ToolCall): ToolOutcome {
        val normalized = normalizer.normalize(call)
        // The period again after the intent: a call it made from a tool without a range takes the question's.
        val fixed = period.apply(intent.apply(period.apply(terms.apply(normalized)), periodNamed = !period.isEmpty))
        noneOfKind(fixed)?.let { return ToolOutcome.Done(fixed, withCurrency(it)) }
        return when (val validation = validator.validate(fixed)) {
            is Validation.Invalid -> ToolOutcome.Rejected(fixed, validation.error)

            is Validation.Valid -> {
                val ranges = ranges(validation.call)
                val changed = fixed != normalized
                val result = beforeRecords(ranges) ?: annotated(validation.call, ranges, changed, run(validation.call))
                ToolOutcome.Done(fixed, withCurrency(result))
            }
        }
    }

    /**
     * "I couldn't find any electricity bills" for a money call whose question names only kinds of bill
     * the ledger has no payee of ([ResolvedTerm.noneOfKind]): any figure would be for other bills
     * (#270). Null when the question names something else too, or the tool doesn't add up money.
     */
    private fun noneOfKind(call: ToolCall): JsonObject? {
        val missing = terms.terms.mapNotNull { it.noneOfKind }.distinct()
        val other = terms.terms.any {
            it.noneOfKind == null && (it.categories.isNotEmpty() || it.merchants.isNotEmpty())
        }
        if (missing.isEmpty() || other || call.name !in MONEY_TOOLS) return null
        val bills = missing.joinToString(" or ") { BillKinds.bills(it) }
        return unavailable("none_of_kind", "I couldn't find any $bills in your records.")
    }

    /** The days each range of a look-back call covers; empty for other tools. */
    private fun ranges(call: ValidCall): List<DateRange> {
        if (call.name !in LOOKS_BACK) return emptyList()
        return RANGE_ARGS.filter { call.has(it) }.mapNotNull { scope.resolve(call.range(it)) }
    }

    private fun beforeRecords(ranges: List<DateRange>): JsonObject? {
        val first = scope.recordsFrom ?: return null
        return ranges.firstOrNull { it.endInclusive < first }?.let { empty ->
            unavailable(
                "before_records",
                "Your records start on ${text.date(first)}, so there is nothing to look at for ${text.period(empty)}.",
            )
        }
    }

    /**
     * [result] with what it answers when Kotlin changed the model's call ([changed]: the question's
     * period or terms), so the model reads the period and filter that really ran; a call that ran
     * as written gets its result as it always did. Where the records start, when the range starts
     * before that month.
     */
    private fun annotated(call: ValidCall, ranges: List<DateRange>, changed: Boolean, result: JsonObject): JsonObject {
        if (ranges.isEmpty() || "unavailable" in result) return result
        val first = scope.recordsFrom
        val partly = first != null && ranges.any { it.start < LocalDate(first.year, first.month, 1) }
        val asked = period.periods.takeIf { changed && it.isNotEmpty() }?.joinToString(" vs ") { it.phrase }
        return buildJsonObject {
            result.forEach { (key, value) -> put(key, value) }
            asked?.let { put("asked", it) }
            if (changed) call.call.args["filter"]?.takeIf { "filter" !in result }?.let { put("filter", it) }
            if (partly) put("records_from", text.date(checkNotNull(first)))
        }
    }

    @Suppress("CyclomaticComplexMethod") // One branch per tool.
    private fun run(call: ValidCall): JsonObject = when (call.name) {
        ToolSchemas.GET_TOTAL_SPEND -> spend.totalSpend(call)
        ToolSchemas.COMPARE_PERIODS -> spend.comparePeriods(call)
        ToolSchemas.SIMULATE_CUT -> spend.simulateCut(call)
        ToolSchemas.LIST_TRANSACTIONS -> list.listTransactions(call)
        ToolSchemas.GET_OWED -> money.owed()
        ToolSchemas.GET_UPCOMING_DUES -> money.upcomingDues(call)
        ToolSchemas.GET_SAFE_TO_SPEND -> money.safeToSpend()
        ToolSchemas.CHECK_AFFORDABILITY -> money.checkAffordability(call)
        ToolSchemas.EXPLAIN_BALANCE_CHANGE -> balanceChange.explainBalanceChange(call)
        ToolSchemas.GET_GOAL_STATUS -> findings.goalStatus(call)
        ToolSchemas.GET_RECURRING -> findings.recurring()
        ToolSchemas.GET_PENDING_REFUNDS -> findings.pendingRefunds()
        ToolSchemas.GET_AVOIDABLE_COSTS -> findings.avoidableCosts(call, CostWords.named(terms.question))
        ToolSchemas.GET_UNEXPLAINED_OUTFLOWS -> findings.unexplainedOutflows(call)
        ToolSchemas.QUERY_MONEY -> queries.query(call)
        else -> error("${call.name} is in ToolSchemas but has no runner")
    }

    private fun withCurrency(result: JsonObject): JsonObject = buildJsonObject {
        put("currency", ledger.snapshot.homeCurrency.code)
        result.forEach { (key, value) -> put(key, value) }
    }
}

/** A result with no numbers, and why: the model tells the user [message] instead of guessing. */
internal fun unavailable(reason: String, message: String): JsonObject = buildJsonObject {
    put("unavailable", reason)
    put("message", message)
}

/** Why a range has no dates: no payday or card cycle yet, or a period that hasn't started. */
internal fun rangeUnavailable(spec: RangeSpec): JsonObject = when ((spec as? RangeSpec.Named)?.range) {
    NamedRange.SINCE_PAYDAY -> unavailable("no_payday", "No regular payday has been found yet.")
    NamedRange.THIS_CARD_CYCLE -> unavailable("no_card_cycle", "No card has a known statement date yet.")
    null -> unavailable("not_started", "That period hasn't started yet.")
    else -> error("$spec always resolves")
}

/** Tools whose ranges look back, so a period the question asked can be checked against them. */
internal val LOOKS_BACK = QuestionPeriod.LOOK_BACK + ToolSchemas.COMPARE_PERIODS

/** Tools that add up or list money, which a kind of bill with no payee can't answer. */
internal val MONEY_TOOLS = setOf(
    ToolSchemas.GET_TOTAL_SPEND,
    ToolSchemas.COMPARE_PERIODS,
    ToolSchemas.LIST_TRANSACTIONS,
    ToolSchemas.QUERY_MONEY,
    ToolSchemas.SIMULATE_CUT,
)

/** The arguments that hold a range. */
internal val RANGE_ARGS = listOf("range", "range_a", "range_b")

/** Lists in results stop at this many items, so a result stays short in the prompt. */
internal const val MAX_ITEMS = 8
