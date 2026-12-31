package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.PeriodCheck
import com.manikant.valo.domain.tools.PeriodVerdict
import com.manikant.valo.domain.tools.QueryDirection
import com.manikant.valo.domain.tools.QuerySort
import com.manikant.valo.domain.tools.QuestionIntent
import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.domain.tools.ToolSchemas
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Answers the app writes itself from a tool's result, with no model words (#270, #274), where
 * the model's wording kept going wrong on the phone and the result already holds everything the
 * answer needs:
 *
 * - **The biggest (or smallest) few payments** ("my top 5 expenses this month"): the total and
 *   each payment with its amount, payee and date, as a numbered list. The model listed four of
 *   five, named most by their category, and dropped the payee.
 * - **The biggest few payees or categories, and card use** ([TopGroups]).
 * - **A table on request** ("…by category as a table"): a lead sentence with the total and a
 *   Markdown table of the result's groups or rows. The model gave a sentence instead.
 * - **An exclusion that left nothing out** ("excluding rent" in a month with no rent): the total,
 *   and plainly that none of it was found, so the total is the same. The model gave the total as
 *   if something had been taken out, with a filler line after it.
 * - **A kind of bill the records have no payee of** ("when did I last pay the electricity bill"
 *   with only phone bills): the tools' own sentence, that none was found. The model wrote "you
 *   haven't paid an electricity bill yet", more than the records say.
 *
 * Every figure is copied from the result as it is written, so the answer is grounded by
 * construction. Anything else (or a result that doesn't fit) is left to the model: null.
 */
internal object BuiltAnswer {

    fun of(question: String, context: TurnContext, outcome: ToolOutcome.Done): String? {
        if (UNAVAILABLE in outcome.json) {
            // A kind of bill with no payee: the tools' own sentence. Any other unavailable is the model's.
            val reason = (outcome.json[UNAVAILABLE] as? JsonPrimitive)?.content
            return (outcome.json["message"] as? JsonPrimitive)?.content?.takeIf { reason == NONE_OF_KIND }
        }
        val result = CategoryNames.of(outcome.json)
        val span = span(result)
        val grouped = TopGroups.of(question, context.intent, result, span)
            .takeIf { outcome.call.name == ToolSchemas.QUERY_MONEY }
        return when {
            AnswerTable.wanted(question) -> AnswerTable.of(result, span, explain = TableNotes.wanted(question))
            grouped != null -> grouped
            topRows(question, context.intent, outcome) -> top(question, context.intent, result, span)
            nothingLeftOut(outcome, result) -> nothingLeftOut(question, context, result, span)
            else -> null
        }
    }

    // --- The biggest few. ---

    /** A `query_money` result with the rows a "top 5" question asked for, and nothing else asked. */
    private fun topRows(question: String, intent: QuestionIntent, outcome: ToolOutcome.Done): Boolean {
        val limit = intent.limit ?: return false
        return outcome.call.name == ToolSchemas.QUERY_MONEY && ROWS in outcome.json && limit > 1 &&
            (intent.sort == QuerySort.LARGEST || intent.sort == QuerySort.SMALLEST) &&
            intent.metric == null && intent.groupBy == null && intent.kind == null &&
            (intent.direction == null || intent.direction == QueryDirection.OUT) &&
            !NOT_PAYMENTS.containsMatchIn(question.lowercase())
    }

    private fun top(question: String, intent: QuestionIntent, result: JsonObject, span: String): String {
        val rows = result.objects(ROWS)
        val noun = noun(question)
        val total = result.text("value") ?: result.text("total")
        if (rows.isEmpty() || total == null) return "I couldn't find any $noun $span."
        val size = if (intent.sort == QuerySort.SMALLEST) "smallest" else "biggest"
        val asked = checkNotNull(intent.limit)
        val lead = when {
            rows.size == 1 && asked > 1 -> "You've spent **$total** $span, and this is your only one:"

            rows.size < asked -> "You've spent **$total** $span, across only ${words(rows.size)} $noun. " +
                "Here they are, $size first:"

            else -> "You've spent **$total** $span. Here are your ${words(rows.size)} $size $noun:"
        }
        val items = rows.mapIndexed { i, row -> "${i + 1}. ${item(row)}" }
        return (listOf(lead, "") + items).joinToString("\n")
    }

    /**
     * "**₹8,000** to Fresh Mart on 3 Dec"; with no payee, its category instead:
     * "**₹8,000** on 3 Dec (Rent, no payee name)".
     */
    private fun item(row: JsonObject): String {
        val amount = "**${row.text("amount").orEmpty()}**"
        val date = row.text("date")?.let { " on $it" }.orEmpty()
        val payee = row.text("payee")?.takeIf { it.isNotBlank() && it != UNKNOWN }
        val category = row.text("category")?.takeIf { it.isNotBlank() && it.lowercase() != OTHER }
        return when {
            payee != null -> "$amount to ${markdownSafe(payee)}$date"
            category != null -> "$amount$date (${markdownSafe(capitalized(category))}, no payee name)"
            else -> "$amount$date (no payee name)"
        }
    }

    /** What the question called them: expenses, purchases, or payments. */
    private fun noun(question: String): String {
        val q = question.lowercase()
        return when {
            "expense" in q -> "expenses"
            "purchase" in q -> "purchases"
            "order" in q -> "orders"
            else -> "payments"
        }
    }

    // --- An exclusion that took nothing out. ---

    private fun nothingLeftOut(outcome: ToolOutcome.Done, result: JsonObject): Boolean {
        val leftOut = result.text(LEFT_OUT) ?: return false
        return outcome.call.name == ToolSchemas.QUERY_MONEY && result.text("metric") == "total" &&
            ROWS !in result && result.keys.none { it.startsWith("by_") } &&
            leftOut.filter(Char::isDigit).all { it == '0' }
    }

    private fun nothingLeftOut(question: String, context: TurnContext, result: JsonObject, span: String): String? {
        val total = result.text("value") ?: return null
        val what = leftOutWords(question, context) ?: "anything to leave out"
        return "You spent **$total** $span. I couldn't find $what in that time, so the total is the same " +
            "with or without it."
    }

    /** "any rent" or "any rent or EMIs": the words after "excluding" that became the exclusion. */
    private fun leftOutWords(question: String, context: TurnContext): String? {
        val lower = question.lowercase()
        val at = EXCEPT.find(lower)?.range?.first ?: return null
        val phrases = context.terms.terms.map { it.phrase.lowercase() }.filter { lower.indexOf(it) >= at }.distinct()
        return phrases.takeIf { it.isNotEmpty() }?.let { "any " + it.joinToString(" or ") }
    }

    // --- Shared. ---

    /** The result's period in words: "this month" for a named range, else "from 1 Dec to 19 Dec". */
    internal fun span(result: JsonObject): String {
        val range = (result["range"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val parts = result.text("period")?.split(" – ")
        return RANGE_WORDS[range] ?: when (parts?.size) {
            null -> "in that time"
            2 -> "from ${parts[0]} to ${parts[1]}"
            else -> "on ${parts.joinToString(" – ")}"
        }
    }

    /**
     * [outcome]'s answer written by the app, as shown after the period check; null to ask the model,
     * also when the period check doesn't pass it as it is (the model then answers, and the check
     * deals with that as usual).
     */
    fun checked(
        question: String,
        context: TurnContext,
        outcome: ToolOutcome.Done,
        runs: List<ToolOutcome>,
        check: PeriodCheck,
    ): String? = of(question, context, outcome)
        ?.takeIf { check.check(context.period, runs, it) == PeriodVerdict.Fine }
        ?.let { periodAnswer(it, PeriodVerdict.Fine, check.recordsNote(runs)) }

    /** A number of rows in words, so the answer adds no digits of its own. */
    private fun words(n: Int): String = NUMBER_WORDS.getOrNull(n) ?: n.toString()

    private const val NONE_OF_KIND = "none_of_kind"
    private const val UNAVAILABLE = "unavailable"
    private const val ROWS = "rows"
    private const val LEFT_OUT = "left_out"
    private const val UNKNOWN = "unknown"
    private const val OTHER = "other"

    private val RANGE_WORDS = mapOf(
        "today" to "today",
        "yesterday" to "yesterday",
        "this_week" to "this week",
        "last_week" to "last week",
        "this_month" to "this month",
        "last_month" to "last month",
        "this_year" to "this year",
        "last_30_days" to "in the last 30 days",
        "last_90_days" to "in the last 90 days",
        "since_payday" to "since payday",
        "this_card_cycle" to "in this card cycle",
    )

    private val NUMBER_WORDS =
        listOf("no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")

    /** "My top 3 merchants", "biggest categories": groups, which the model's answer handles. */
    private val NOT_PAYMENTS = Regex("""\b(merchants?|shops?|stores?|categor(y|ies)|places?|brands?|payees?|who)\b""")

    private val EXCEPT =
        Regex("""\b(except|excluding|without|apart from|other than|not counting|besides|minus|but not)\b""")
}
