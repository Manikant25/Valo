package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.QueryGroup
import com.manikant.valo.domain.tools.QueryMetric
import com.manikant.valo.domain.tools.QuerySort
import com.manikant.valo.domain.tools.QuestionIntent
import kotlinx.serialization.json.JsonObject

/**
 * The biggest few groups and how often each card is used, written by the app from a
 * `query_money` result ([BuiltAnswer], #243 QA-01):
 *
 * - **"My top 5 merchants this year"**: the total, then each payee (or category) with its amount,
 *   biggest first. The model gave the five biggest single payments instead, all to one payee.
 * - **"Which card do I use least?"**: the card with the fewest payments, then every card with its
 *   count and amount.
 *
 * Every figure is copied from the result as it is written. Null when the result doesn't fit.
 */
internal object TopGroups {

    fun of(question: String, intent: QuestionIntent, result: JsonObject, span: String): String? {
        val group = intent.groupBy
        val groups = group?.let { result.objects("by_${it.wire}") }.orEmpty()
        return when {
            group == null || groups.isEmpty() -> null

            group == QueryGroup.INSTRUMENT && intent.metric == QueryMetric.COUNT -> cards(intent, result, groups, span)

            group in BIGGEST && intent.metric == null && intent.limit != null ->
                biggest(question, intent, result, groups, span)

            else -> null
        }
    }

    private fun biggest(
        question: String,
        intent: QuestionIntent,
        result: JsonObject,
        groups: List<JsonObject>,
        span: String,
    ): String? {
        val total = result.text("total") ?: return null
        val noun = noun(question, checkNotNull(intent.groupBy))
        val size = if (intent.sort == QuerySort.SMALLEST) "smallest" else "top"
        val lead = if (groups.size == 1) {
            "You've spent **$total** $span. Your $size ${noun.removeSuffix("s")}:"
        } else {
            "You've spent **$total** $span. Here are your $size ${groups.size} $noun:"
        }
        val items = groups.mapIndexed { i, g ->
            "${i + 1}. ${markdownSafe(capitalized(g.text("name").orEmpty()))}: **${g.text("amount")}**"
        }
        return (listOf(lead, "") + items).joinToString("\n")
    }

    private fun cards(intent: QuestionIntent, result: JsonObject, groups: List<JsonObject>, span: String): String {
        val first = groups.first()
        val most = if (intent.sort == QuerySort.SMALLEST) "least" else "most"
        // The total count is said too: it is the figure the result leads with.
        val all = result.text("value")?.let { "You made $it card payments $span. " }.orEmpty()
        val lead = "${all}The card you've used $most is **${markdownSafe(first.text("name").orEmpty())}**, " +
            "with ${payments(first)} (${first.text("amount")})."
        if (groups.size == 1) return lead
        val items = groups.map { g ->
            "- ${markdownSafe(g.text("name").orEmpty())}: ${payments(g)}, ${g.text("amount")}"
        }
        return (listOf(lead, "", "All your cards $span:") + items).joinToString("\n")
    }

    private fun payments(group: JsonObject): String {
        val n = group.text("count")?.toIntOrNull() ?: 0
        return if (n == 1) "1 payment" else "$n payments"
    }

    /** What the question called them: payees, merchants, shops or categories. */
    private fun noun(question: String, group: QueryGroup): String {
        val q = question.lowercase()
        return when {
            group == QueryGroup.CATEGORY -> "categories"
            "payee" in q -> "payees"
            "shop" in q -> "shops"
            "store" in q -> "stores"
            else -> "merchants"
        }
    }

    private val BIGGEST = setOf(QueryGroup.MERCHANT, QueryGroup.CATEGORY)
}
