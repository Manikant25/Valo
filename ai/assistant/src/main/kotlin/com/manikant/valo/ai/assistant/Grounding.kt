package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.datetime.number
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal

/** How an answer passed the grounding check, for the eval's failure rate (PROJECT §8). */
enum class Grounding {
    /** Every number was in the sources the first time. */
    FIRST_TRY,

    /** The first answer had a number from nowhere; the retry didn't. */
    RETRIED,

    /**
     * A later sentence had a number from nowhere: the stream stopped there and the answer is the
     * sentences before it, every number in them grounded (#274).
     */
    TRIMMED,

    /** Both tries had numbers from nowhere, so the answer is [TemplateAnswer] built from the results. */
    TEMPLATE,
}

/** The numbers in an answer that no source gives, as the answer wrote them. Empty when it is grounded. */
data class GroundingResult(val ungrounded: List<String>) {
    val grounded: Boolean get() = ungrounded.isEmpty()
}

/**
 * The grounding checker (PROJECT §8): every number in an answer (amounts in any currency and
 * locale format, percentages, dates, counts) must appear in what this turn gave the model: the
 * question, the tool results, the snapshot, the user's notes and today's date. Earlier turns of
 * the chat are not a source: their figures may be out of date (a conversation can be continued
 * days later), so a number found only there is a mistake too. The model never adds, converts or
 * estimates, so a number from nowhere is a mistake, however plausible.
 *
 * Numbers are compared by value, not by text: "21300" matches "₹21,300", "1.234,56" matches
 * "1,234.56", and "1,23,456" matches "123,456". A separator is read as grouping and, when it is
 * the last one with one or two digits after it, also as a decimal point; either reading may
 * match. Words and month names aren't checked: a date is checked through its day and year.
 *
 * An answer is Markdown (#274), so it is read as the chat shows it ([AnswerMarkdown.plainText]):
 * `**₹4,024**` is ₹4,024, a table cell is its figure, and a numbered list's "4." is no figure.
 */
object GroundingChecker {

    /** Small numbers that need no source: "1 card", "your top 3", "100%". */
    private val CONSTANTS: Set<String> = setOf("0", "1", "2", "3", "100")

    fun check(answer: String, sources: List<String>): GroundingResult {
        val allowed = allowed(sources)
        // The words as the chat shows them (#274): no list numbers, no Markdown around a figure.
        val words = AnswerMarkdown.plainText(answer, markers = false)
        return GroundingResult(numbers(words).filter { found -> found.values.none { it in allowed } }.map { it.text })
    }

    /** What a question's answer may take numbers from: this turn only, never [TurnContext.history]. */
    fun sources(question: String, context: TurnContext, runs: List<ToolOutcome>): List<String> = buildList {
        add(question)
        add("${context.today.day} ${context.today.month.number} ${context.today.year}")
        context.snapshot?.let(::add)
        addAll(context.notes)
        runs.forEach { add(it.json.toString()) }
    }

    /** Every value a number in [sources] may be read as, and the [CONSTANTS]. */
    internal fun allowed(sources: List<String>): Set<String> =
        sources.flatMapTo(CONSTANTS.toHashSet()) { source -> numbers(source).flatMap { it.values } }

    /** The numbers in [text] where they are, for checking an answer as it streams ([StreamCheck]). */
    internal fun found(text: String): List<Found> = numbers(text)

    internal class Found(val text: String, val values: Set<String>, val range: IntRange)

    private fun numbers(text: String): List<Found> = NUMBER.findAll(text).map { match ->
        val groups = DIGITS.findAll(match.value).map { it.value }.toList()
        val whole = groups.joinToString("")
        val values = buildSet {
            add(canonical(whole))
            // Money has at most 2 decimals, so "3,000" is three thousand, never 3.000.
            if (groups.size > 1 && groups.last().length <= MAX_DECIMALS) {
                add(canonical(groups.dropLast(1).joinToString("") + "." + groups.last()))
            }
        }
        Found(match.value, values, match.range)
    }.toList()

    private fun canonical(number: String): String = BigDecimal(number).stripTrailingZeros().toPlainString()

    /** Digit runs joined by grouping or decimal marks: `,`, `.`, `'`, and the no-break spaces. */
    private val NUMBER = Regex("""\d+(?:[.,'’  ]\d+)*""")
    private val DIGITS = Regex("""\d+""")
    private const val MAX_DECIMALS = 2
}

/**
 * The answer shown when the model's wording failed the grounding check twice (PROJECT §8): the
 * figures of the last result that ran, as the result wrote them, so nothing in it can be wrong.
 * Null when no result has figures to show.
 */
object TemplateAnswer {

    fun of(runs: List<ToolOutcome>): String? {
        val result = runs.filterIsInstance<ToolOutcome.Done>().lastOrNull()?.json
        val lines = result?.let { figures(CategoryNames.of(it)) }.orEmpty()
        return lines.takeIf { it.isNotEmpty() }
            ?.let { (listOf(HEADER) + it.take(MAX_LINES).map { line -> "• $line" }).joinToString("\n") }
    }

    private fun figures(result: JsonObject): List<String> = result.entries.flatMap { (key, value) ->
        when {
            key.startsWith("range") || key == "view" -> emptyList()
            value is JsonPrimitive && value.content.any(Char::isDigit) -> listOf("${label(key)}: ${value.content}")
            value is JsonArray -> value.filterIsInstance<JsonObject>().mapNotNull(::item)
            else -> emptyList()
        }
    }

    /** One row of a breakdown or list: its name and its amount or date. */
    private fun item(row: JsonObject): String? {
        val name = (row["name"] ?: row["merchant"] ?: row["instrument"] ?: row["payee"]) as? JsonPrimitive
        val figure = (row["amount"] ?: row["owed"] ?: row["total"] ?: row["date"]) as? JsonPrimitive
        return if (name != null && figure != null) {
            "${name.content.replaceFirstChar { it.uppercaseChar() }}: ${figure.content}"
        } else {
            null
        }
    }

    private fun label(key: String): String =
        key.replace("_pct", " %").replace('_', ' ').replaceFirstChar { it.uppercaseChar() }

    private const val HEADER = "Here's what I found:"
    private const val MAX_LINES = 8
}
