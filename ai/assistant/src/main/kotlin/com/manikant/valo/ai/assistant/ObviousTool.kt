package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolSchemas
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The tool call for a question that can only mean one thing (#282), so the chat skips the model's
 * tool-pick turn (about 1.3–1.7 s on the Fold4) and the model only writes the answer.
 *
 * Deliberately narrow: whole questions in a few fixed shapes ("How much did I spend last month?",
 * "What do I owe?", "What subscriptions am I paying for?"), with no follow-up, no filter words the
 * terms resolved, nothing to group or compare. Anything else, or anything in doubt, goes to the
 * model as before. The tools still apply the question's own period and terms (#270), so a range
 * written here can't change what is counted.
 */
internal object ObviousTool {

    fun route(question: String, context: TurnContext): ToolCall? {
        if (context.history.isNotEmpty() || context.terms.terms.isNotEmpty()) return null
        val q = question.trim().lowercase().replace('’', '\'').replace(SPACES, " ")
        val total = TOTAL_SPEND.matchEntire(q)
        return if (total != null) {
            RANGES[total.groups["period"]?.value?.trim().orEmpty()]?.let { range ->
                ToolCall(
                    ToolSchemas.GET_TOTAL_SPEND,
                    JsonObject(mapOf("range" to JsonPrimitive(range), "view" to JsonPrimitive("spent"))),
                )
            }
        } else {
            NO_ARGS.firstOrNull { (pattern, _) -> pattern.matches(q) }?.let { (_, tool) -> ToolCall(tool) }
        }
    }

    private val SPACES = Regex("""\s+""")

    /** The periods a plain total names, as the tool's range names; none said means this month (the prompt's rule). */
    private val RANGES = mapOf(
        "" to "this_month",
        "today" to "today",
        "this week" to "this_week",
        "last week" to "last_week",
        "this month" to "this_month",
        "last month" to "last_month",
        "this year" to "this_year",
    )

    private val TOTAL_SPEND = Regex(
        """(?:how much|what) (?:did|have|do) (?:i|we) (?:spend|spent)(?: in total| so far| altogether)?""" +
            """(?<period> today| this week| last week| this month| last month| this year)?(?: so far)?\s*\??""",
    )

    private val NO_ARGS: List<Pair<Regex, String>> = listOf(
        Regex(
            """(?:what|how much) do (?:i|we) owe(?: on (?:my|our|the) (?:credit )?cards?)?(?: right now| now)?\s*\??""",
        ) to
            ToolSchemas.GET_OWED,
        Regex("""(?:what|which) subscriptions (?:am i|are we|do i|do we) (?:paying for|pay for|have)\s*\??""") to
            ToolSchemas.GET_RECURRING,
        Regex("""(?:how much is|what's|what is) safe to spend(?: right now| now| today)?\s*\??""") to
            ToolSchemas.GET_SAFE_TO_SPEND,
        Regex("""(?:are there )?any refunds? (?:still )?pending\s*\??""") to ToolSchemas.GET_PENDING_REFUNDS,
    )
}

/**
 * The one message for a question the app already ran the tool for ([ObviousTool], #282): the
 * question's own message, without the tool-pick examples (no pick is asked for), then the tool's
 * [result] as [PromptBuilder.toolResult] words it.
 */
internal fun PromptBuilder.routedAnswer(question: String, context: TurnContext, result: String): String =
    question(question, context.copy(examples = emptyList())) + "\n\n" + result
