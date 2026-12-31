package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.RangeSpec
import com.manikant.valo.domain.tools.AskedPeriod
import com.manikant.valo.domain.tools.RangeWire
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolLedger
import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.domain.tools.ToolSchemas
import com.manikant.valo.domain.tools.datesOf
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A breakdown over several periods as one table, on request (#274): no one tool gives a breakdown
 * for more than one period, and the model picked one that couldn't. The app runs a breakdown per
 * column itself ([plan]: a `get_total_spend` per period, grouped by category or payee) and writes
 * one table with a column per period and their totals ([table]). Every figure is the results' own.
 *
 * - **Two periods side by side** ("by category for October and November"); two periods compared
 *   with an explanation asked for are broken down by category, since two totals can't say what
 *   changed.
 * - **Month by month by category** ("…month by month for the last three months, by category"):
 *   a column per calendar month of the asked range, at most [MAX_MONTHS]; a month the range only
 *   partly covers is cut to it.
 */
internal object SideBySide {

    /** The breakdowns to run, the table's column for each, and its lead. */
    class Plan(val calls: List<ToolCall>, val headers: List<String>, val lead: (List<JsonObject>) -> String)

    /** The plan for [question], or null when it isn't a breakdown table over several periods. */
    fun plan(question: String, context: TurnContext, ledger: ToolLedger): Plan? {
        val q = question.lowercase()
        val asked = GROUPS.entries.firstOrNull { (pattern, _) -> pattern.containsMatchIn(q) }?.value
        val periods = context.period.periods
        return when {
            !AnswerTable.wanted(question) -> null

            periods.size == 2 -> (asked ?: CATEGORY.takeIf { TableNotes.wanted(question) })?.let { group ->
                twoPeriods(periods, ledger, group)
            }

            periods.size == 1 && asked != null && MONTHLY.containsMatchIn(q) ->
                ledger.datesOf(periods.single().spec)?.let { months(it, ledger.today, asked) }

            else -> null
        }
    }

    /**
     * The earlier period first, however the question put them ("this month vs last month"), so the
     * columns read left to right in time and a note's "up from … to …" goes the right way.
     */
    private fun twoPeriods(asked: List<AskedPeriod>, ledger: ToolLedger, group: String): Plan {
        val (first, second) = asked.map { ledger.datesOf(it.spec)?.start }
        val periods = if (first != null && second != null && second < first) asked.reversed() else asked
        val headers = periods.map { capitalized(it.phrase) }
        return Plan(periods.map { call(it.spec, group) }, headers) {
            val (first, second) = headers.map(TableNotes::inSentence)
            "Here's your spending ${BY_WORDS.getValue(group)}, $first and $second side by side:"
        }
    }

    /** A column per calendar month of [range], cut to it at the ends; null for fewer than two or too many. */
    private fun months(range: DateRange, today: LocalDate, group: String): Plan? {
        val columns = generateSequence(LocalDate(range.start.year, range.start.month, 1)) {
            it.plus(1, DateTimeUnit.MONTH)
        }
            .takeWhile { it <= range.endInclusive }
            .map { first ->
                val last = first.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY)
                val start = maxOf(first, range.start)
                val end = minOf(last, range.endInclusive)
                val whole = start == first && end == last && last <= today
                val spec = if (whole) RangeSpec.CalendarMonth(first.year, first.month) else RangeSpec.Custom(start, end)
                spec to "${capitalized(first.month.name.lowercase().take(MONTH_LETTERS))} ${first.year}"
            }
            .toList()
        if (columns.size !in 2..MAX_MONTHS) return null
        return Plan(columns.map { (spec, _) -> call(spec, group) }, columns.map { it.second }) { results ->
            val from = results.first().text("period")?.substringBefore(" – ")
            val to = results.last().text("period")?.substringAfter(" – ")
            val span = if (from != null && to != null) " from $from to $to" else ""
            "Here's your spending ${BY_WORDS.getValue(group)}, month by month$span:"
        }
    }

    private fun call(spec: RangeSpec, group: String) = ToolCall(
        ToolSchemas.GET_TOTAL_SPEND,
        JsonObject(
            mapOf(
                "range" to RangeWire.encode(spec),
                "view" to JsonPrimitive("spent"),
                "group_by" to JsonPrimitive(group),
            ),
        ),
    )

    /**
     * The table from [plan]'s breakdowns [outcomes] (in its order), or null when any is missing,
     * unavailable, or has no breakdown. A column wholly before the records starts is left out, if
     * two are left. With [explain], what moved most from the first column to the last follows it
     * ([TableNotes.sideBySide]).
     */
    fun table(plan: Plan, outcomes: List<ToolOutcome>, explain: Boolean = false): String? {
        // A breakdown for a period wholly before the ledger's first record: no column for it.
        val kept = outcomes.zip(plan.headers).filterNot { (outcome, _) ->
            (outcome as? ToolOutcome.Done)?.json?.text(UNAVAILABLE) == BEFORE_RECORDS
        }
        val done = kept.map { it.first }.filterIsInstance<ToolOutcome.Done>()
        val results = done.map { CategoryNames.of(it.json) }
        val key = results.firstOrNull()?.keys?.firstOrNull { it in COLUMNS }
        val groups = results.map { result -> key?.let { result.objects(it).mapNotNull(::group).toMap() }.orEmpty() }
        val usable = outcomes.size == plan.calls.size && done.size == kept.size && done.size >= 2 &&
            done.none { UNAVAILABLE in it.json }
        if (!usable || key == null || groups.all { it.isEmpty() }) return null
        val names = groups.flatMap { it.keys }.distinct().sortedBy { it == OTHERS }
        val headers = kept.map { it.second }
        val lines = listOf(
            "| ${COLUMNS.getValue(key)} | ${headers.joinToString(" | ") { cell(it) }} |",
            "| --- |" + " ---: |".repeat(headers.size),
        ) + names.map { name ->
            "| ${cell(name)} | ${groups.joinToString(" | ") { cell(it[name] ?: NONE) }} |"
        } + totalRow(totals(results))
        val note = if (explain) note(headers, groups, totals(results)) else null
        return (listOf(plan.lead(results), "") + lines + listOfNotNull(note?.let { "\n$it" })).joinToString("\n")
    }

    /** What moved most, from the first column to the last. */
    private fun note(headers: List<String>, groups: List<Map<String, String>>, totals: List<String>?): String? =
        TableNotes.sideBySide(
            listOf(headers.first(), headers.last()),
            listOf(groups.first(), groups.last()),
            totals?.let { listOf(it.first(), it.last()) },
            title = if (headers.size > 2) "From ${headers.first()} to ${headers.last()}, what changed most:" else null,
        )

    /** Every column's total, or null when any has none. */
    private fun totals(results: List<JsonObject>): List<String>? =
        results.map { it.text("total") }.takeIf { totals -> totals.all { it != null } }?.map { it.orEmpty() }

    private fun totalRow(totals: List<String>?): List<String> =
        totals?.let { listOf("| **Total** | ${it.joinToString(" | ") { total -> "**${cell(total)}**" }} |") }.orEmpty()

    /** A group's (name, amount); the "5 others" bucket of any column is one "Others" row. */
    private fun group(item: JsonObject): Pair<String, String>? {
        val name = item.text("name")
        val amount = item.text("amount")
        return if (name == null || amount == null) {
            null
        } else {
            (if (OTHERS_BUCKET.matches(name)) OTHERS else capitalized(name)) to amount
        }
    }

    private fun cell(text: String): String = markdownSafe(text.replace('\n', ' ').trim())

    private const val UNAVAILABLE = "unavailable"
    private const val OTHERS = TableNotes.OTHERS
    private const val CATEGORY = "category"
    private const val BEFORE_RECORDS = "before_records"
    private val BY_WORDS = mapOf(CATEGORY to "by category", "merchant" to "by payee")

    /** At most this many month columns: wider tables stop being readable on a phone. */
    private const val MAX_MONTHS = 6
    private const val MONTH_LETTERS = 3

    /** A group a period has none of. */
    private const val NONE = "–"

    private val COLUMNS = mapOf("by_category" to "Category", "by_merchant" to "Paid to")
    private val OTHERS_BUCKET = Regex("""\d+ others?""")

    private val GROUPS = linkedMapOf(
        Regex("""\bcategor(y|ies)\b""") to CATEGORY,
        Regex("""\b(merchants?|shops?|stores?|payees?|where i (spent|shopped))\b""") to "merchant",
    )

    private val MONTHLY =
        Regex("""\b(month by month|month-by-month|each month|every month|per month|monthly|month-?wise)\b""")
}
