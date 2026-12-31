package com.manikant.valo.domain.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What an answer to a `query_money` result must say (#270): the figure asked for (`value`), with
 * what it is (an average says it is one), the baseline beside it, money in and spent for savings,
 * the weekend and weekday totals, the highest and lowest month, and every row or month when the
 * question asked for a list. An answer that gives the total for an average, or one figure for the
 * top five, is a silent substitution even when its numbers are grounded.
 */
internal object QueryFigures {

    /** The figures the result leads with, by key, in the order an answer gives them. */
    private val KEYS = listOf(
        "value", "usual", "vs_usual", "previous_total", "money_in", "spent", "savings_rate", "weekends", "weekdays",
        "highest", "lowest", "top", "least",
    )

    fun check(done: List<ToolOutcome.Done>, answer: String): PeriodVerdict {
        val result = done.lastOrNull { it.call.name == ToolSchemas.QUERY_MONEY && "unavailable" !in it.json }?.json
            ?: return PeriodVerdict.Fine
        val figures = figures(result)
        val said = squash(answer)
        val missing = figures.filter { (_, value) -> numbers(value.substringAfter(": ")).any { it !in said } }
            .map { it.first }
        val metric = (result["metric"] as? JsonPrimitive)?.content.orEmpty()
        val wordsMissing = metric.startsWith("average") && !AVERAGE_WORDS.containsMatchIn(answer)
        val all = (missing + if (wordsMissing) listOf("that it is an $metric") else emptyList()).distinct()
        return if (all.isEmpty()) PeriodVerdict.Fine else PeriodVerdict.MissingFigures(all, sentence(result, figures))
    }

    /** (label, display string) for each figure the answer must give. */
    private fun figures(result: JsonObject): List<Pair<String, String>> {
        val metric = (result["metric"] as? JsonPrimitive)?.content ?: "total"
        val out = KEYS.mapNotNull { key ->
            (result[key] as? JsonPrimitive)?.content?.let { (if (key == "value") metric else label(key)) to it }
        }
            .filter { it.second != "none" }.toMutableList()
        val rows = (result["rows"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        if (rows.size >
            1
        ) {
            rows.forEach { row -> out += "${row.text("payee")} on ${row.text("date")}" to row.text("amount") }
        }
        val months = (result["by_month"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        if (months.isNotEmpty() && "highest" !in result) months.forEach { out += it.text("name") to it.text("amount") }
        // "food vs shopping": each side's figure.
        (result["by_term"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .forEach { out += it.text("name") to it.text("amount") }
        return out
    }

    private fun sentence(result: JsonObject, figures: List<Pair<String, String>>): String {
        val period = (result["period"] as? JsonPrimitive)?.content ?: "that period"
        return "Here's what I found for $period: " + figures.joinToString("; ") { (label, value) -> "$label $value" } +
            "."
    }

    private fun label(key: String): String = when (key) {
        "usual" -> "usual for as many days"
        "vs_usual" -> "against usual:"
        "previous_total" -> "the period before"
        "money_in" -> "money in"
        "spent" -> "spent"
        "weekends" -> "weekends"
        "weekdays" -> "weekdays"
        "highest" -> "highest month"
        "lowest" -> "lowest month"
        "savings_rate" -> "savings rate"
        "top" -> "the most:"
        "least" -> "the least:"
        else -> key
    }

    private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()

    /** The numbers in a display string, digits only: "₹4,43,033.69" → "44303369"; "Oct 2026: ₹9" → "2026", "9". */
    private fun numbers(display: String): List<String> =
        NUMBER.findAll(display).map { it.value.filter(Char::isDigit) }.filter { it.isNotEmpty() }.toList()

    private fun squash(text: String): String = text.replace(Regex("""(?<=\d)[,  .'](?=\d)"""), "")

    private val NUMBER = Regex("""\d[\d,.]*""")

    private val AVERAGE_WORDS = Regex(
        """(?i)\b(average|avg|mean|per (day|week|month|transaction|order|ride)|a (day|week|month)|each (day|""" +
            """week|month)|daily|weekly|monthly)\b""",
    )
}
