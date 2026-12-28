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

    /** What [intent] asks for that [outcome] lacks, in words for the answer ("an average per week"), or null. */
    fun missing(intent: QuestionIntent, outcome: ToolOutcome.Done): String? {
        if (outcome.call.name == ToolSchemas.QUERY_MONEY) return null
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

    private val METRIC_WORDS = mapOf(
        QueryMetric.COUNT to "how many there were",
        QueryMetric.MEDIAN to "the median",
        QueryMetric.MIN to "the smallest one",
        QueryMetric.MAX to "the biggest one",
        QueryMetric.SHARE to "its share of your spending",
        QueryMetric.AVG to "an average",
    )
}
