package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.domain.tools.ToolSchemas
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * How long an answer should be (#274): set per turn from the tool that ran, the size of its result
 * and the question, never a fixed word cap. One figure gets a sentence; a breakdown or comparison
 * gets its main points; an explanation (a balance change, affordability, a goal, "why") gets a
 * short paragraph that actually explains. A long list stays in the card under the answer.
 *
 * The token ceiling ([LocalModelEngine.MAX_OUTPUT_TOKENS]) is only a safety net well above any of
 * these; an answer that still reaches it is cut back to its last whole sentence.
 *
 * The Markdown each length may use rides along (bold for the key figure; a list or a table only
 * for a breakdown), in the result's message rather than the fixed system prompt, which has to
 * leave room for the snapshot, examples and history (PromptBuilder's budget).
 */
enum class AnswerLength(private val guide: String) {
    FIGURE("one short, warm sentence with the figure in **bold**, and nothing about what you can't tell"),
    POINTS(
        "two or three sentences or a short list on what stands out, the key figure in **bold**; a table only " +
            "to compare several items across two or more values",
    ),

    /** Two periods side by side: both totals are what the user compares, so both are said. */
    COMPARE("one or two sentences with both totals and the change, the change in **bold**"),
    EXPLAIN("two to four sentences on why or what it means, the key figure in **bold**"),
    ;

    /**
     * The line the result message gives the model, with a hint about a long result's rows. A
     * caveat is allowed only for what the question asked and the result lacks ([Caveat]).
     */
    fun line(rows: Int, missing: String? = null, grouped: Boolean = false): String = buildString {
        // A breakdown's answer opened with "You spent a total of", which STYLE rules out; named
        // beside the bold figure, the model drops it (#359).
        val said = if (grouped) guide.replaceFirst(BOLD, "$BOLD (never \"a total of\")") else guide
        append("Length: ").append(said).append(". ").append(STYLE)
        if (rows >= LONG_RESULT) append(" The card lists all the rows; name only the two or three that matter.")
        if (missing != null) append(' ').append(Caveat.line(missing))
    }

    companion object {
        /** A result with this many rows in one list is a long one: the card shows it, the words pick. */
        const val LONG_RESULT = 4

        /** How every answer reads (#274): straight to the point, like a person, never a bot. */
        private const val STYLE =
            """Talk to the user as "you" with contractions (you've, can't), starting with the answer; never """ +
                """"a total of", "this result" or "cannot"; no greeting, praise, filler, sign-off or closing """ +
                "line that restates the answer; don't list what the card shows; finish every sentence."

        /** The results' key for a question they can't answer (`:domain:tools` MoneyTools). */
        private const val UNAVAILABLE = "unavailable"

        /** The prefix of a result's breakdown keys (`:domain:tools`: `by_category`, `by_month`…). */
        private const val BREAKDOWN = "by_"

        private const val BOLD = "in **bold**"

        /** The length for an answer to [question] from [outcome]. */
        fun of(question: String, outcome: ToolOutcome.Done): AnswerLength {
            // An "unavailable" result's message is the answer: said as it is, not padded out.
            if (UNAVAILABLE in outcome.json) return FIGURE
            val byTool = BY_TOOL[outcome.call.name] ?: POINTS
            // A result split into groups is a breakdown, however the question put it ("break it
            // down"): asked for one figure, the model gave the total and dropped the groups (#359).
            val byResult = if (grouped(outcome.json)) POINTS else FIGURE
            val asked = question.lowercase()
            val byQuestion = when {
                EXPLAIN_WORDS.containsMatchIn(asked) -> EXPLAIN
                POINTS_WORDS.containsMatchIn(asked) -> POINTS
                else -> FIGURE
            }
            return maxOf(byTool, byResult, byQuestion)
        }

        /** Whether [result] has a breakdown with rows in it. */
        fun grouped(result: JsonObject): Boolean =
            result.any { (key, value) -> key.startsWith(BREAKDOWN) && value is JsonArray && value.isNotEmpty() }

        /** The longest list in a result: how many rows the card would show. */
        fun rows(result: JsonObject): Int = result.values.maxOfOrNull(::rows) ?: 0

        private fun rows(element: JsonElement): Int = when (element) {
            is JsonArray -> maxOf(element.size, element.maxOfOrNull(::rows) ?: 0)
            is JsonObject -> element.values.maxOfOrNull(::rows) ?: 0
            else -> 0
        }

        private val BY_TOOL = mapOf(
            ToolSchemas.GET_TOTAL_SPEND to FIGURE,
            ToolSchemas.GET_OWED to FIGURE,
            ToolSchemas.GET_SAFE_TO_SPEND to FIGURE,
            ToolSchemas.GET_UPCOMING_DUES to FIGURE,
            ToolSchemas.GET_PENDING_REFUNDS to FIGURE,
            ToolSchemas.COMPARE_PERIODS to COMPARE,
            ToolSchemas.LIST_TRANSACTIONS to POINTS,
            ToolSchemas.GET_RECURRING to POINTS,
            ToolSchemas.GET_AVOIDABLE_COSTS to POINTS,
            ToolSchemas.GET_UNEXPLAINED_OUTFLOWS to POINTS,
            ToolSchemas.EXPLAIN_BALANCE_CHANGE to EXPLAIN,
            ToolSchemas.CHECK_AFFORDABILITY to EXPLAIN,
            ToolSchemas.GET_GOAL_STATUS to EXPLAIN,
            ToolSchemas.SIMULATE_CUT to EXPLAIN,
        )

        /** Questions that want a reason or a judgement, in English and Hinglish. */
        private val EXPLAIN_WORDS = Regex(
            """\b(why|how come|explain|afford|should i|plan|goal|reach|what if|kyun|kyu)\b""",
        )

        /** Questions that want a comparison or a breakdown. */
        private val POINTS_WORDS = Regex(
            """\b(compare|compared|vs|versus|difference|breakdown|break down|where did|which|top|biggest|""" +
                """list|each)\b""",
        )
    }
}
