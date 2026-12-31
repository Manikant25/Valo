package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.PeriodVerdict
import com.manikant.valo.domain.tools.QuestionIntent
import com.manikant.valo.domain.tools.QuestionPeriod
import com.manikant.valo.domain.tools.QuestionTerms
import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.domain.tools.ToolSchemas
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** One earlier exchange in the chat: the question and the answer Valo gave. */
data class ChatTurn(val question: String, val answer: String)

/** A verified example for the prompt: a question and the reply it should get (a tool call as JSON, or text). */
data class FewShotExample(val question: String, val reply: String)

/**
 * What goes into one question's prompt besides the question (PROJECT §8 job 2): the snapshot,
 * the question's resolved terms, examples, notes and the last turns.
 */
data class TurnContext(
    /** Today in the user's time zone. */
    val today: LocalDate,
    /** About 150 tokens of precomputed facts as display strings: spent, owed, next due, safe-to-spend. */
    val snapshot: String? = null,
    /**
     * Fuzzy words already turned into exact filters ("car" → fuel and FASTag), with the user's
     * edits. The tools apply them too, so they hold whatever the model writes.
     */
    val terms: QuestionTerms = QuestionTerms.NONE,
    /**
     * The periods the question asked for, read from its words ([com.manikant.valo.domain.tools.PeriodParser]).
     * The tools apply them too, so they hold whatever range the model writes (#270).
     */
    val period: QuestionPeriod = QuestionPeriod.NONE,
    /** What the question asks for besides period and terms (an average, the biggest five…); the tools apply it. */
    val intent: QuestionIntent = QuestionIntent.NONE,
    val examples: List<FewShotExample> = emptyList(),
    /** The user's own notes ("8,000 to Ramesh is rent"). */
    val notes: List<String> = emptyList(),
    /** Earlier turns, oldest first; only the last [PromptBuilder.MAX_HISTORY] are used. */
    val history: List<ChatTurn> = emptyList(),
)

/**
 * Builds the assistant's prompts (PROJECT §8): a fixed system prompt, which the runtime reads once
 * and reuses for every question (KV cache), and one message per question with what changes:
 * today's date, the money snapshot, examples, notes, the last two turns and the question.
 *
 * The system prompt and a question's message stay under [budget] tokens together (target 1,200,
 * so the first token comes fast). When they wouldn't, the older history goes first, then
 * examples, then the last exchange (a follow-up's meaning), then notes; the snapshot and the
 * question always stay.
 */
class PromptBuilder(private val counter: TokenCounter = EstimatedTokenCounter, val budget: Int = DEFAULT_BUDGET) {

    /**
     * The fixed part: role, rules and the tool list. It names no date, currency or user data, so
     * the runtime reads it once and reuses it for every question and every user.
     */
    fun systemPrompt(): String = buildString {
        appendLine(
            "You are Valo, a private money assistant. You read the user's money data via tools; " +
                "you can't move money.",
        )
        appendLine()
        appendLine("Rules:")
        RULES.forEach { appendLine("- $it") }
        appendLine()
        append(ToolSchemas.promptList())
    }

    /** The message for one question, trimmed so that it and [systemPrompt] fit the [budget]. */
    fun question(question: String, context: TurnContext): String {
        val system = counter.count(systemPrompt())
        var trimmed = context.copy(history = context.history.takeLast(MAX_HISTORY))
        while (true) {
            val message = render(question, trimmed)
            if (system + counter.count(message) <= budget) return message
            trimmed = shorter(trimmed) ?: return message
        }
    }

    /** Tokens the system prompt and a question's message take together, after trimming. */
    fun tokens(question: String, context: TurnContext): Int =
        counter.count(systemPrompt()) + counter.count(question(question, context))

    /**
     * A tool's result (or its argument errors) for the model, and what to do next: with the
     * answer's length for this [question] and result ([AnswerLength], #274).
     */
    fun toolResult(
        outcome: ToolOutcome,
        callsLeft: Int,
        question: String = "",
        intent: QuestionIntent = QuestionIntent.NONE,
    ): String = buildString {
        when (outcome) {
            is ToolOutcome.Done -> {
                appendLine("Result of ${outcome.call.name}:")
                appendLine(CategoryNames.of(outcome.json).toString())
                append(
                    if (callsLeft > 0) {
                        val headline = headline(outcome)?.let { ", giving $it in words (the card shows the rest)" }
                        "Answer the question from this result${headline.orEmpty()}, or call one more tool if you need it."
                    } else {
                        "Answer the question now from the results you have. Don't call another tool."
                    },
                )
                val length = AnswerLength.of(question, outcome)
                val missing = Caveat.missing(intent, outcome, question)
                // Only the spend total's breakdown opened with "a total of" (#359); other prompts stay as they were.
                val grouped = outcome.call.name == ToolSchemas.GET_TOTAL_SPEND && AnswerLength.grouped(outcome.json)
                append(' ').append(length.line(AnswerLength.rows(outcome.json), missing, grouped))
            }

            is ToolOutcome.Rejected -> {
                appendLine("That call was invalid, so nothing ran:")
                appendLine(outcome.json.toString())
                append("Call the tool again with the arguments fixed, or answer without it.")
            }
        }
    }

    /**
     * What the answer's words must give: the result's [HEADLINES] keys it has. Null for any other
     * tool, and for a result that is `unavailable` (its message is the answer), unless it lists
     * amounts with no exchange rate: those are said too. `compare_periods` has a headline only
     * when amounts were left out; otherwise its card leads. Refunds of earlier purchases are asked
     * for only when they took the total below zero; otherwise the card shows them.
     */
    private fun headline(outcome: ToolOutcome.Done): String? {
        val negative = outcome.json[TOTAL]?.jsonPrimitive?.contentOrNull?.trimStart()?.startsWith("-") == true
        val keys = HEADLINES[outcome.call.name].orEmpty()
            .filter { it in outcome.json && (it != EARLIER_REFUNDS || negative) }
        val leftOut = keys.any { it.startsWith(NOT_CONVERTED) }
        if (outcome.call.name == ToolSchemas.COMPARE_PERIODS && !leftOut) return null
        return keys.takeIf { it.isNotEmpty() }?.joinToString(" and ")
    }

    /** After an answer with numbers no result, snapshot or note gives ([GroundingChecker]). */
    fun ungrounded(numbers: List<String>): String =
        "These numbers in your answer aren't in the results or the snapshot: ${numbers.distinct().joinToString(
            ", ",
        )}. " +
            "Answer again, copying every amount, date and percentage exactly as the results write " +
            "them. Never add, convert or estimate."

    /**
     * After an answer whose results don't cover the period the question asked, or that names
     * another period than its results cover (#270).
     */
    fun periodMismatch(verdict: PeriodVerdict): String = when (verdict) {
        is PeriodVerdict.NotCovered ->
            "No result covers ${verdict.asked}, the period the question asks about. Call a tool for that period, " +
                "or say plainly which period you can look at instead."

        is PeriodVerdict.Mislabelled ->
            "Your answer says ${verdict.named.distinct().joinToString(", ")}, " +
                "but the results are for ${verdict.asked}. " +
                "Answer again in plain text for ${verdict.asked}."

        is PeriodVerdict.MissingFigures ->
            "Your answer leaves out ${verdict.missing.distinct().joinToString(", ")} from the result. " +
                "Answer again in plain text, copying those figures exactly as the result writes them."

        PeriodVerdict.Fine -> error("no mismatch")
    }

    /** After a reply that looked like a tool call but wasn't valid JSON. */
    fun malformedReply(): String =
        """That wasn't a valid tool call. Reply with exactly one JSON object {"tool": name, "args": {...}}, """ +
            "or answer in plain text."

    private fun render(question: String, context: TurnContext): String = buildString {
        appendLine("Today is ${dayText(context.today)}.")
        context.snapshot?.let {
            appendLine("Money snapshot:")
            appendLine(it.trim())
        }
        if (context.terms.terms.isNotEmpty()) {
            appendLine("Resolved terms:")
            context.terms.terms.forEach { term ->
                // A kind of bill the records have no payee of (#270): the tools say so.
                val filter = if (term.noneOfKind != null) "none in the records" else term.filterJson().toString()
                appendLine("- ${term.phrase.lowercase()} = $filter")
            }
        }
        if (context.period.needsLine) {
            // One line, only for a period the range names can't say or one carried from earlier:
            // the tools use it whatever range is written. A named range ("last month") needs none.
            val from = if (context.period.carried) ", from earlier in this chat" else ""
            appendLine(
                "Resolved period (the tools use it$from): ${context.period.periods.joinToString(" vs ") {
                    it.text
                }}",
            )
        }
        if (context.notes.isNotEmpty()) {
            appendLine("The user's notes:")
            context.notes.forEach { appendLine("- ${it.trim()}") }
        }
        if (context.examples.isNotEmpty()) {
            appendLine("Examples:")
            context.examples.forEach {
                appendLine("User: ${it.question.trim()}")
                appendLine("Reply: ${it.reply.trim()}")
            }
        }
        if (context.history.isNotEmpty()) {
            appendLine("Earlier in this chat:")
            context.history.forEach {
                appendLine("User: ${it.question.trim()}")
                appendLine("Valo: ${it.answer.trim().take(MAX_ANSWER_CHARS)}")
            }
        }
        append("Question: ${question.trim()}")
    }

    /** [context] with one thing less, or null when nothing optional is left. */
    private fun shorter(context: TurnContext): TurnContext? = when {
        context.history.size > 1 -> context.copy(history = context.history.drop(1))
        context.examples.isNotEmpty() -> context.copy(examples = context.examples.dropLast(1))
        context.history.isNotEmpty() -> context.copy(history = emptyList())
        context.notes.isNotEmpty() -> context.copy(notes = context.notes.dropLast(1))
        else -> null
    }

    private fun dayText(date: LocalDate): String {
        val weekday = date.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercaseChar() }
        return "$weekday ${date.day} ${MONTHS[date.month.ordinal]} ${date.year}"
    }

    companion object {
        /** PROJECT §8: the prompt for a question stays under this many tokens. */
        const val DEFAULT_BUDGET = 1_200

        /** "The last 2 turns" (PROJECT §8). */
        const val MAX_HISTORY = 2

        /** An earlier answer is cut to this length in the history; the numbers that matter are at the start. */
        private const val MAX_ANSWER_CHARS = 300

        private val MONTHS = Month.entries.map { month ->
            month.name.take(3).lowercase().replaceFirstChar { it.uppercaseChar() }
        }

        /**
         * The figures an answer must say for the tools whose card leads with them (#166). Without
         * them, answers left every figure to the card ("it's within your safe to spend"), quoted
         * the snapshot's safe-to-spend instead of what is left after a purchase, or listed the
         * rows and dropped the total. Keys are the results' (`:domain:tools` MoneyTools).
         */
        private val HEADLINES = mapOf(
            ToolSchemas.CHECK_AFFORDABILITY to listOf("affordable", "available_until_payday_after"),
            ToolSchemas.GET_SAFE_TO_SPEND to listOf("per_day", "payday", NOT_CONVERTED),
            ToolSchemas.GET_OWED to listOf("total_owed", NOT_CONVERTED),
            ToolSchemas.GET_UPCOMING_DUES to listOf("open_total", NOT_CONVERTED),
            // With categories named in words, the model would list them and skip the total (#171).
            // What a total left out for want of a rate is said beside it, never dropped (#243 QA-06).
            // Refunds of earlier purchases are said too: they can take a total below zero (#243 QA-07).
            ToolSchemas.GET_TOTAL_SPEND to
                listOf(TOTAL, "total_in_currency", NOT_CONVERTED, EARLIER_REFUNDS),
            ToolSchemas.COMPARE_PERIODS to listOf("change", "not_converted_a", "not_converted_b"),
            // The cost type the question named, not every cost's total (#234).
            ToolSchemas.GET_AVOIDABLE_COSTS to listOf("asked_total"),
            // Asked for in words, so the answer doesn't copy the key ("unexplained_total ₹0").
            ToolSchemas.GET_UNEXPLAINED_OUTFLOWS to listOf("unexplained_total", NOT_CONVERTED),
            // The figure asked for, and what goes beside it (#270): an average must say it is one.
            ToolSchemas.QUERY_MONEY to listOf(
                "metric", "value", "usual", "vs_usual", "previous_total", "money_in", "spent", "weekends", "weekdays",
                "highest", "lowest", "top", "least", "savings_rate", "rows", "by_month", "by_term", NOT_CONVERTED,
            ),
        )

        /** The results' key for amounts with no exchange rate (`:domain:tools` ToolExecutor). */
        private const val NOT_CONVERTED = "not_converted"

        private const val TOTAL = "total"

        /** Refunds in a spend total whose purchases came before its range (`:domain:tools` SpendTools). */
        private const val EARLIER_REFUNDS = "refunds_of_earlier_purchases"

        private val RULES = listOf(
            """For a money question, reply with one tool call: {"tool": name, "args": {...}}. Then answer """ +
                "from its result, or call one more tool. " +
                """If no data is needed or the snapshot answers, reply {"answer": "..."}.""",
            "Copy amounts, dates and percentages exactly from results or the snapshot. Never add, convert or " +
                "invent numbers.",
            "Ranges are names from the list, never dates; with no period given, use this_month. " +
                "view is spent, unless the question is about money leaving accounts (cash_flow).",
            "Amounts in arguments are whole numbers as said (8,000 is 8000). Use ids from the snapshot and " +
                """"Resolved terms" filters exactly.""",
            // Unchanged by #243: the headline asks for "not_converted" in words when a result has it, so
            // answers with every amount converted see the same prompt as before.
            """If a result is "unavailable", give its message. "not_converted": some amounts have no """ +
                """exchange rate yet. "credit_balance" is money a card owes the user, not a debt.""",
            "No investment, tax, insurance or loan advice, no product picks.",
            // #274: no word cap. Each result's message says how long this answer should be and which
            // Markdown fits (AnswerLength); the card under the answer (K-01) shows the figures.
            "Talk like a warm, plain-spoken friend in the user's language; kind, never shaming, no bot phrases " +
                "or emoji.",
        )
    }
}
