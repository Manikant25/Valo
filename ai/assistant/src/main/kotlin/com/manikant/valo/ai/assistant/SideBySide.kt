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

    /** The two breakdowns [question] needs, or null when it isn't a two-period breakdown table. */
    fun calls(question: String, context: TurnContext): List<ToolCall>? {
        if (!AnswerTable.wanted(question)) return null
        val periods = context.period.periods.takeIf { it.size == 2 } ?: return null
        val q = question.lowercase()
        val group = GROUPS.entries.firstOrNull { (pattern, _) -> pattern.containsMatchIn(q) }?.value ?: return null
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
     * null when either is missing, unavailable, or has no breakdown.
     */
    fun table(context: TurnContext, outcomes: List<ToolOutcome>): String? {
        val done = outcomes.filterIsInstance<ToolOutcome.Done>()
        if (done.size != 2 || done.size != outcomes.size || done.any { UNAVAILABLE in it.json }) return null
        val results = done.map { CategoryNames.of(it.json) }
        val key = results.first().keys.firstOrNull { it in COLUMNS } ?: return null
        val groups = results.map { result -> result.objects(key).mapNotNull(::group).toMap() }
        if (groups.any { it.isEmpty() }) return null
        val names = (groups[0].keys + groups[1].keys).distinct().sortedBy { it == OTHERS }
        val headers = context.period.periods.map { capitalized(it.phrase) }
        val lines = listOf(
            "| ${COLUMNS.getValue(key)} | ${headers.joinToString(" | ") { cell(it) }} |",
            "| --- | ---: | ---: |",
        ) + names.map { name ->
            "| ${cell(name)} | ${groups.joinToString(" | ") { cell(it[name] ?: NONE) }} |"
        } + results.map { it.text("total") }.takeIf { totals -> totals.all { it != null } }
            ?.let { totals -> listOf("| **Total** | ${totals.joinToString(" | ") { "**${cell(it.orEmpty())}**" }} |") }
            .orEmpty()
        val by = if (key == BY_CATEGORY) "by category" else "by payee"
        val lead = "Here's your spending $by, ${headers[0]} and ${headers[1]} side by side:"
        return "$lead\n\n${lines.joinToString("\n")}"
    }

    /** A group's (name, amount); the "5 others" bucket of either period is one "Others" row. */
    private fun group(item: JsonObject): Pair<String, String>? {
        val name = item.text("name") ?: return null
        val amount = item.text("amount") ?: return null
        return (if (OTHERS_BUCKET.matches(name)) OTHERS else capitalized(name)) to amount
    }

    private fun cell(text: String): String = markdownSafe(text.replace('\n', ' ').trim())

    private const val UNAVAILABLE = "unavailable"
    private const val BY_CATEGORY = "by_category"
    private const val OTHERS = "Others"

    /** A group a period has none of. */
    private const val NONE = "–"

    private val COLUMNS = mapOf(BY_CATEGORY to "Category", "by_merchant" to "Paid to")
    private val OTHERS_BUCKET = Regex("""\d+ others?""")

    private val GROUPS = linkedMapOf(
        Regex("""\bcategor(y|ies)\b""") to "category",
        Regex("""\b(merchants?|shops?|stores?|payees?|where i (spent|shopped))\b""") to "merchant",
    )
}
