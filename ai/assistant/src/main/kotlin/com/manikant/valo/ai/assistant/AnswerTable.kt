package com.manikant.valo.ai.assistant

import kotlinx.serialization.json.JsonObject

/**
 * A table the user asked for ("…as a table", "in a table", "tabular"), built by the app from the
 * result's groups or rows (#274): a lead sentence with the total, then a GFM table, amounts
 * right-aligned. The small model, asked for a table, wrote a sentence instead; one written by
 * the app is complete and every figure in it is the result's own. A comparison of two periods
 * (`compare_periods`) has no list: its table is the two periods, their totals and the change.
 */
internal object AnswerTable {

    /** Whether [question] asks for its answer as a table. */
    fun wanted(question: String): Boolean = TABLE.containsMatchIn(question.lowercase())

    /** The answer for a table request from [result] (category names already in words); null when it has no list. */
    fun of(result: JsonObject, span: String, explain: Boolean = false): String? =
        if (PERIOD_A in result) comparison(result, explain) else listed(result, span, explain)

    /** A breakdown's or the rows' table, or null when the result has neither. */
    private fun listed(result: JsonObject, span: String, explain: Boolean): String? {
        val (key, items) = list(result) ?: return null
        val lead = lead(result, key, span)
        val table = if (key == ROWS) rows(items) else groups(key, items)
        val note = if (explain && key != ROWS) note(key, items) else null
        return table?.let { listOfNotNull(lead, it, note).joinToString("\n\n") }
    }

    /**
     * What the question asked to be explained: month by month, the highest, lowest and biggest
     * move; any other breakdown, its biggest groups.
     */
    private fun note(key: String, items: List<JsonObject>): String? {
        val pairs = items.mapNotNull { item ->
            val name = item.text("name")
            val amount = item.text("amount")
            if (name == null || amount == null) null else capitalized(name) to amount
        }
        return if (key == BY_MONTH) TableNotes.months(pairs) else TableNotes.biggest(pairs)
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

    /**
     * Two periods side by side: each with its total, then the change. Left to the model when some
     * of it couldn't be converted, which the answer must say. A period still running ("this
     * month" against last month) is said to cover fewer days so far; two whole months of
     * different lengths aren't worth a word.
     */
    private fun comparison(result: JsonObject, explain: Boolean): String? {
        val shown = listOf(PERIOD_A, "period_b", "total_a", "total_b").map { result.text(it) }
        if (shown.any { it == null } || result.keys.any { it.startsWith("not_converted") }) return null
        val (periodA, periodB, totalA, totalB) = shown.map { it.orEmpty() }
        val column = if (result.text("view") == "cash_flow") "Money out" else "Spent"
        val lines = listOfNotNull(
            "| Period | $column |",
            "| --- | ---: |",
            "| ${cell(periodA)} | ${cell(totalA)} |",
            "| ${cell(periodB)} | ${cell(totalB)} |",
            result.text("change")?.let { "| Change | ${cell(it)} |" },
        )
        val daysA = result.text("days_a")
        val daysB = result.text("days_b")
        val running = listOf("range_a", "range_b").any { result.text(it)?.startsWith(RUNNING) == true }
        val note = if (running && daysA != null && daysB != null) {
            listOf("", "One of them is still going, so they cover different days so far: $daysA and $daysB.")
        } else {
            emptyList()
        }
        val why = result.text("change")?.takeIf {
            explain
        }?.let { listOf("", TableNotes.comparison(periodA, periodB, it)) }
        return (listOf("Here's how $periodA compares with $periodB:", "") + lines + note + why.orEmpty())
            .joinToString("\n")
    }

    /** A cell's text on one line, with nothing Markdown would read as formatting. */
    private fun cell(text: String): String = markdownSafe(text.replace('\n', ' ').trim())

    private const val BY = "by_"
    private const val BY_MONTH = "by_month"
    private const val PERIOD_A = "period_a"

    /** Named ranges that are still going: this week, this month, this year, this card cycle. */
    private const val RUNNING = "this_"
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
