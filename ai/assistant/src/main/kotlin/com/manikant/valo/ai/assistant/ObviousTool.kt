package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.engines.RangeSpec
import com.manikant.valo.domain.tools.QuestionPeriod
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolSchemas
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The tool call for a question that can only mean one thing (#282), so the chat skips the model's
 * tool-pick turn (about 1.3–1.7 s on the Fold4) and the model only writes the answer.
 *
 * Two kinds:
 * - **A few fixed questions with no arguments**: "What do I owe?", "What subscriptions am I paying
 *   for?", "What's safe to spend?", "Any refunds pending?".
 * - **How much was spent**: "How much did I spend last month?", "How much did I spend on food in
 *   the last 3 months?", "average daily spending last month", "what did I spend last month, by
 *   category?". The call is a plain spend total; the tools then set what the question's own words
 *   decided ([com.manikant.valo.domain.tools.ToolExecutor]): the filter from its resolved term,
 *   the range from its period, and an average, a weekday split and the like turn it into the
 *   `query_money` call it needs (#270). Only one term, at most one period, nothing compared,
 *   excluded, listed or ranked, and no word that points at another tool.
 *
 * No follow-ups: an earlier question may change what this one means. Anything in doubt goes to the
 * model as before.
 */
internal object ObviousTool {

    fun route(question: String, context: TurnContext): ToolCall? {
        if (context.history.isNotEmpty()) return null
        val q = question.trim().lowercase().replace('’', '\'').replace(SPACES, " ")
        val fixed = NO_ARGS.firstOrNull { (pattern, _) -> pattern.matches(q) }?.second
        return when {
            fixed != null -> ToolCall(fixed).takeIf { context.terms.terms.isEmpty() }
            else -> spend(q, context)
        }
    }

    /** A spend total for [q], or null when it isn't plainly one. */
    private fun spend(q: String, context: TurnContext): ToolCall? {
        val terms = context.terms
        val period = context.period
        val plain = SPEND.containsMatchIn(q) && !OTHER.containsMatchIn(q) && terms.terms.size <= 1 &&
            !terms.except && period.periods.size <= 1 && !period.carried
        // "on Ravi" with no term found for it: the model works out what it is. "on christmas day" is
        // the period, not something bought: the model listed that day's payments and never added them up.
        val rest = withoutPeriods(WEEK_PART.replace(q, ""), period)
        val named = terms.terms.isNotEmpty() || !NAMES_SOMETHING.containsMatchIn(rest)
        if (!plain || !named) return null
        val range = (period.periods.singleOrNull()?.spec as? RangeSpec.Named)?.range?.wire ?: DEFAULT_RANGE
        val args = linkedMapOf("range" to JsonPrimitive(range), "view" to JsonPrimitive("spent"))
        GROUPS.entries.firstOrNull { (pattern, _) -> pattern.containsMatchIn(q) }?.let { (_, group) ->
            args["group_by"] = JsonPrimitive(group)
        }
        return ToolCall(ToolSchemas.GET_TOTAL_SPEND, JsonObject(args))
    }

    /** [q] without the words of its periods and the word before each ("on christmas day", "in march"). */
    private fun withoutPeriods(q: String, period: QuestionPeriod): String =
        period.periods.map { it.phrase.lowercase() }.filter { it.isNotBlank() }.fold(q) { text, phrase ->
            text.replace(Regex("""\b$PERIOD_WORD(?:the )?${Regex.escape(phrase)}\b"""), " ")
        }

    /** A word that may come before a period: "on" christmas day, "in" march. */
    private const val PERIOD_WORD = """(?:(?:on|in|for|during|over|from|since) )?"""

    private val SPACES = Regex("""\s+""")

    /** The prompt's rule: no period said means this month. The question's own period replaces it when it has one. */
    private const val DEFAULT_RANGE = "this_month"

    private val NO_ARGS: List<Pair<Regex, String>> = listOf(
        Regex(
            """(?:what|how much) do (?:i|we) owe(?: on (?:my|our|the) (?:credit )?cards?)?(?: right now| now)?\s*\??""",
        ) to ToolSchemas.GET_OWED,
        Regex("""(?:what|which) subscriptions (?:am i|are we|do i|do we) (?:paying for|pay for|have)\s*\??""") to
            ToolSchemas.GET_RECURRING,
        Regex("""(?:how much is|what's|what is) safe to spend(?: right now| now| today)?\s*\??""") to
            ToolSchemas.GET_SAFE_TO_SPEND,
        Regex("""(?:are there )?any refunds? (?:still )?pending\s*\??""") to ToolSchemas.GET_PENDING_REFUNDS,
    )

    /** A question about how much was spent, said the usual ways. */
    private val SPEND = Regex(
        """^(?:""" +
            """(?:how much|what)(?: money)? (?:did|have|do|has) (?:i|we) (?:spend|spent)\b""" +
            """|how much (?:i|we) (?:spend|spent)\b""" +
            """|(?:what's|whats|what is|what was|how much is|how much was) (?:my|our) """ +
            """(?:total |average |avg |daily |weekly |monthly )?(?:spend|spending)\b""" +
            """|(?:total|average|avg|daily|weekly|monthly|weekend|weekday)(?: \w+)? (?:spend|spending)\b""" +
            """|how much (?:on|for) \w""" +
            """|spent (?:in|on|this|last|today|yesterday)\b""" +
            """|(?:spend|spending) (?:in|on|this|last|today|yesterday|past)\b""" +
            """)""",
    )

    /**
     * Words that make it more than a total, or another tool's question: comparing, a budget or an
     * affordability check, owing and dues, refunds and subscriptions, goals and cuts, savings and
     * income, why and where, single payments, the biggest few, splits the totals don't do,
     * currencies and trips, cash and statements.
     */
    private val OTHER = Regex(
        """\b(?:than|versus|vs|compare[sd]?|comparison|more|less|difference|afford|budget|left|remaining|safe|""" +
            """owe|owed|due|dues|overdue|refunds?|subscriptions?|recurring|autopay|mandates?|goals?|fund|cut|""" +
            """save|saved|saving|savings|income|earn|earned|salary|received|got|why|where|when|which|who|""" +
            """paid|pay|payments?|transactions?|bills?|emi|loans?|biggest|largest|top|most|least|highest|lowest|""" +
            """split|broken|breakdown|each|every|card|cards|account|accounts|method|channel|currency|currencies|""" +
            """euros?|dollars?|rupees?|usd|eur|abroad|trip|converted|cash|atm|cycle|statement|since|""" +
            """excluding|except|without|apart|besides|other than|if|would|should|could|can|will|forecast|""" +
            """predict|expected|on track|by the end)\b""",
    )

    /** "on weekends", "on weekdays": a split the tools make from the question's words, not a thing bought. */
    private val WEEK_PART = Regex("""\b(?:on|at|over|during) (?:the )?(?:weekends?|weekdays?)\b""")

    /** A word after which the question names what the money went on. */
    private val NAMES_SOMETHING = Regex("""\b(?:on|at|for|to|from|with)\b""")

    /** "by category", "by merchant": the totals' own groups. */
    private val GROUPS = linkedMapOf(
        Regex("""\bby (?:category|categories)\b""") to "category",
        Regex("""\bby (?:merchant|merchants|shop|shops|store|stores)\b""") to "merchant",
    )
}

/**
 * The one message for a question the app already ran the tool for ([ObviousTool], #282): the
 * question's own message, without the tool-pick examples (no pick is asked for), then the tool's
 * [result] as [PromptBuilder.toolResult] words it.
 */
internal fun PromptBuilder.routedAnswer(question: String, context: TurnContext, result: String): String =
    question(question, context.copy(examples = emptyList())) + "\n\n" + result
