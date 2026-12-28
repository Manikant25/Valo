package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.QueryDirection
import com.manikant.valo.domain.tools.QueryMetric
import com.manikant.valo.domain.tools.QuestionIntent
import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.domain.tools.ToolSchemas

/**
 * What the question asked for that the result doesn't give (#274): Kotlin decides when an answer
 * may say "I can't work out … yet", so a plain figure question gets a plain answer. On the phone,
 * leaving it to the model gave every single-figure answer a stiff tail ("…but I cannot tell you
 * more about that specific spending").
 *
 * Read from the question's parsed intent (#270's [QuestionIntent]): an average, median, smallest,
 * largest, share or count, a split by something, or money in and savings. `query_money` computes
 * those itself, so after it nothing is missing; a split is there when the result has rows.
 */
object Caveat {

    /**
     * What [question] (read as [intent]) asks for that [outcome] lacks, in words for the answer
     * ("an average per week"), or null. Besides the intent: a part left out ("but not the
     * hostel mess") the call didn't leave out, an amount in another currency the result doesn't
     * show, and the money held right now when the result is something else.
     */
    fun missing(intent: QuestionIntent, outcome: ToolOutcome.Done, question: String = ""): String? {
        val asked = question.lowercase()
        val result = outcome.json.toString()
        val currency = IN_CURRENCY.find(asked)?.groupValues?.get(1)
        return when {
            BALANCE.containsMatchIn(asked) && BALANCE_KEYS.none { it in result } ->
                "how much your accounts hold right now"

            outcome.call.name == ToolSchemas.QUERY_MONEY -> null

            EXCEPT.containsMatchIn(asked) && "exclude" !in outcome.call.args -> "the total with that part left out"

            currency != null && CURRENCY_MARKS.getValue(currency).none { it in result } -> "the amount in $currency"

            else -> fromIntent(intent, outcome)
        }
    }

    private fun fromIntent(intent: QuestionIntent, outcome: ToolOutcome.Done): String? {
        val split = intent.groupBy?.takeIf { AnswerLength.rows(outcome.json) == 0 }
        val metric = intent.metric
        return when {
            intent.direction == QueryDirection.BOTH && SAVINGS_KEYS.none { it in outcome.json } -> "your savings"
            metric == QueryMetric.AVG -> "an average" + (intent.per?.let { " ${it.label}" } ?: "")
            metric != null && metric != QueryMetric.SUM -> METRIC_WORDS.getValue(metric)
            split != null -> "a split by ${split.wire}"
            else -> null
        }
    }

    /** The result message's line for a question that asked for [missing]. */
    fun line(missing: String): String =
        "The question also asks for $missing, which this result doesn't give: after the figure, add one short, " +
            "natural sentence like \"I can't work out $missing yet.\""

    private val SAVINGS_KEYS = listOf("savings_rate", "net", "money_in")

    private val EXCEPT =
        Regex("""\b(except|excluding|without|apart from|other than|not counting|but not|leaving out)\b""")

    private val BALANCE = Regex(
        """\b(money (do|have) i (have|got)|how much (do|have) i (have|got)|my balance|""" +
            """balance (now|right now|today)|in my (bank|account|accounts))\b""",
    )

    /** Keys of a result that gives what accounts hold ("held" in safe-to-spend is money kept back, not this). */
    private val BALANCE_KEYS = listOf("\"balance\"", "\"balances\"", "\"accounts\"")

    private val IN_CURRENCY = Regex("""\bin (euros?|dollars?|pounds?|usd|eur|gbp)\b""")
    private val CURRENCY_MARKS: Map<String, List<String>> = buildMap {
        listOf("euro", "euros", "eur").forEach { put(it, listOf("EUR", "€")) }
        listOf("dollar", "dollars", "usd").forEach { put(it, listOf("USD", "$")) }
        listOf("pound", "pounds", "gbp").forEach { put(it, listOf("GBP", "£")) }
    }

    private val METRIC_WORDS = mapOf(
        QueryMetric.COUNT to "how many there were",
        QueryMetric.MEDIAN to "the median",
        QueryMetric.MIN to "the smallest one",
        QueryMetric.MAX to "the biggest one",
        QueryMetric.SHARE to "its share of your spending",
        QueryMetric.AVG to "an average",
    )
}
