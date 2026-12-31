package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.RangeWire
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.domain.tools.ToolSchemas
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A breakdown of two periods as one table, on request ("my spending by category for October and
 * November, as a table", #274). No one tool gives a breakdown for two periods, and the model picked
 * one that couldn't (the biggest payment of one month). The app runs the breakdown for each period
 * itself ([calls]: a `get_total_spend` per period, grouped by category or payee) and writes one
 * table with a column per period and their totals ([table]). Every figure is the results' own.
 */
internal object SideBySide {

    /**
     * The two breakdowns [question] needs, or null when it isn't a two-period breakdown table. Two
     * periods compared with an explanation asked for ("…and explain the biggest changes") are
     * broken down by category: two totals alone can't say what changed.
     */
    fun calls(question: String, context: TurnContext): List<ToolCall>? {
        val periods = context.period.periods
        val q = question.lowercase()
        val group = GROUPS.entries.firstOrNull { (pattern, _) -> pattern.containsMatchIn(q) }?.value
            ?: CATEGORY.takeIf { TableNotes.wanted(question) }
        if (!AnswerTable.wanted(question) || periods.size != 2 || group == null) return null
        return periods.map { period ->
            ToolCall(
                ToolSchemas.GET_TOTAL_SPEND,
                JsonObject(
                    mapOf(
                        "range" to RangeWire.encode(period.spec),
                        "view" to JsonPrimitive("spent"),
                        "group_by" to JsonPrimitive(group),
                    ),
                ),
            )
        }
    }

    /**
     * The table from the two breakdowns [outcomes] (in the order of the question's periods), or
     * null when either is missing, unavailable, or has no breakdown. With [explain], what moved
     * most follows it ([TableNotes.sideBySide]).
     */
    fun table(context: TurnContext, outcomes: List<ToolOutcome>, explain: Boolean = false): String? {
        val done = outcomes.filterIsInstance<ToolOutcome.Done>()
        val results = done.map { CategoryNames.of(it.json) }
        val key = results.firstOrNull()?.keys?.firstOrNull { it in COLUMNS }
        val groups = results.map { result -> key?.let { result.objects(it).mapNotNull(::group).toMap() }.orEmpty() }
        val usable = done.size == 2 && done.size == outcomes.size && done.none { UNAVAILABLE in it.json }
        if (!usable || key == null || groups.any { it.isEmpty() }) return null
        val names = (groups[0].keys + groups[1].keys).distinct().sortedBy { it == OTHERS }
        val headers = context.period.periods.map { capitalized(it.phrase) }
        val lines = listOf(
            "| ${COLUMNS.getValue(key)} | ${headers.joinToString(" | ") { cell(it) }} |",
            "| --- | ---: | ---: |",
        ) + names.map { name ->
            "| ${cell(name)} | ${groups.joinToString(" | ") { cell(it[name] ?: NONE) }} |"
        } + totalRow(totals(results))
        val by = if (key == BY_CATEGORY) "by category" else "by payee"
        val lead = "Here's your spending $by, ${headers[0]} and ${headers[1]} side by side:"
        val note = if (explain) TableNotes.sideBySide(headers, groups, totals(results)) else null
        return (listOf(lead, "") + lines + listOfNotNull(note?.let { "\n$it" })).joinToString("\n")
    }

    /** Both periods' totals, or null when either has none. */
    private fun totals(results: List<JsonObject>): List<String>? =
        results.map { it.text("total") }.takeIf { totals -> totals.all { it != null } }?.map { it.orEmpty() }

    private fun totalRow(totals: List<String>?): List<String> =
        totals?.let { listOf("| **Total** | ${it.joinToString(" | ") { total -> "**${cell(total)}**" }} |") }.orEmpty()

    /** A group's (name, amount); the "5 others" bucket of either period is one "Others" row. */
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
    private const val BY_CATEGORY = "by_category"
    private const val OTHERS = TableNotes.OTHERS
    private const val CATEGORY = "category"

    /** A group a period has none of. */
    private const val NONE = "–"

    private val COLUMNS = mapOf(BY_CATEGORY to "Category", "by_merchant" to "Paid to")
    private val OTHERS_BUCKET = Regex("""\d+ others?""")

    private val GROUPS = linkedMapOf(
        Regex("""\bcategor(y|ies)\b""") to "category",
        Regex("""\b(merchants?|shops?|stores?|payees?|where i (spent|shopped))\b""") to "merchant",
    )
}
