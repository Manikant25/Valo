package com.manikant.valo.ai.assistant

import kotlinx.serialization.json.JsonObject

/**
 * A table the user asked for ("…as a table", "in a table", "tabular"), built by the app from the
 * result's groups or rows (#274): a lead sentence with the total, then a GFM table, amounts
 * right-aligned. The small model, asked for a table, wrote a sentence instead; one written by
 * the app is complete and every figure in it is the result's own.
 */
internal object AnswerTable {

    /** Whether [question] asks for its answer as a table. */
    fun wanted(question: String): Boolean = TABLE.containsMatchIn(question.lowercase())

    /** The answer for a table request from [result] (category names already in words); null when it has no list. */
    fun of(result: JsonObject, span: String): String? {
        val (key, items) = list(result) ?: return null
        val lead = lead(result, key, span)
        val table = if (key == ROWS) rows(items) else groups(key, items)
        return table?.let { "$lead\n\n$it" }
    }

    /** The first list to draw: a breakdown (`by_…`) before rows. */
    private fun list(result: JsonObject): Pair<String, List<JsonObject>>? {
        val key = result.keys.firstOrNull { it.startsWith(BY) && result.objects(it).isNotEmpty() && it in GROUPS }
            ?: ROWS.takeIf { result.objects(it).isNotEmpty() }
            ?: return null
        return key to result.objects(key)
    }

    private fun lead(result: JsonObject, key: String, span: String): String {
        val what = if (result.text("direction") == "in") "money in" else "spending"
        val total = result.text("total")?.takeIf { result.text("metric") in setOf(null, "total") }
            ?: result.text("value")?.takeIf { result.text("metric") == "total" }
        val by = GROUPS[key]?.second
        return when {
            key == ROWS -> "Here are the payments $span:"
            total != null -> "Here's your $what $by $span, **$total** in all:"
            else -> "Here's your $what $by $span:"
        }
    }

    private fun groups(key: String, items: List<JsonObject>): String? {
        val header = GROUPS[key]?.first
        val lines = items.mapNotNull { item ->
            val name = item.text("name")
            val amount = item.text("amount")
            if (name == null || amount == null) null else "| ${cell(capitalized(name))} | ${cell(amount)} |"
        }
        return if (header == null || lines.isEmpty()) {
            null
        } else {
            (listOf("| $header | Amount |", "| --- | ---: |") + lines).joinToString("\n")
        }
    }

    private fun rows(items: List<JsonObject>): String? {
        val lines = items.mapNotNull { row ->
            val amount = row.text("amount") ?: return@mapNotNull null
            val payee = row.text("payee")?.takeIf { it != UNKNOWN } ?: "No payee name"
            "| ${cell(row.text("date").orEmpty())} | ${cell(payee)} | " +
                "${cell(capitalized(row.text("category").orEmpty()))} | " +
                "${cell(amount)} |"
        }
        if (lines.isEmpty()) return null
        return (listOf("| Date | Paid to | Category | Amount |", "| --- | --- | --- | ---: |") + lines)
            .joinToString("\n")
    }

    /** A cell's text on one line, with nothing Markdown would read as formatting. */
    private fun cell(text: String): String = markdownSafe(text.replace('\n', ' ').trim())

    private const val BY = "by_"
    private const val ROWS = "rows"
    private const val UNKNOWN = "unknown"

    /** A breakdown's key → its column's name and the words for it in the lead. */
    private val GROUPS = mapOf(
        "by_category" to ("Category" to "by category"),
        "by_merchant" to ("Paid to" to "by merchant"),
        "by_month" to ("Month" to "month by month"),
        "by_week" to ("Week" to "week by week"),
        "by_weekday" to ("Day" to "by day of the week"),
        "by_instrument" to ("Card or account" to "by card and account"),
        "by_channel" to ("Paid by" to "by how you paid"),
        "by_currency" to ("Currency" to "by currency"),
        "by_term" to ("What" to "side by side"),
    )

    private val TABLE = Regex(
        """\b(as|in|into|in the form of) (a |the )?(table|tabular form)\b|\btabular\b|\btable (form|format|view)\b|""" +
            """\b(make|draw|give me|show me|show it as|put it in) a table\b""",
    )
}
