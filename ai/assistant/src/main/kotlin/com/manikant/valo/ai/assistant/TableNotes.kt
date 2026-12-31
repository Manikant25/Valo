package com.manikant.valo.ai.assistant

import java.math.BigDecimal

/**
 * The few lines under a table the app wrote, when the question also asked for an explanation
 * ("…in a table, and explain the biggest changes", #274): what moved most between two periods,
 * the highest and lowest month and the biggest move between months, or the biggest groups of one
 * period. The amounts are read only to rank the rows; every figure written is copied from the
 * result as it is shown, so the lines stay grounded by construction and add no sums of their own.
 */
internal object TableNotes {

    /** Whether [question] asks for more than the table: why, what changed, an explanation. */
    fun wanted(question: String): Boolean = EXPLAIN.containsMatchIn(question.lowercase())

    /**
     * Two periods side by side ([headers]): the rows that moved most, each with both amounts
     * ([groups], one map per period; a group a period has none of is missing), then which period
     * came to more ([totals], or none).
     */
    fun sideBySide(
        headers: List<String>,
        groups: List<Map<String, String>>,
        totals: List<String>?,
        title: String? = null,
    ): String? {
        val (first, second) = headers.map(::inSentence)
        val moves = groups.flatMap { it.keys }.distinct().filter { it != OTHERS }.mapNotNull { name ->
            val a = groups[0][name]
            val b = groups[1][name]
            val change = (amount(b) ?: BigDecimal.ZERO) - (amount(a) ?: BigDecimal.ZERO)
            Triple(name, a to b, change).takeIf { change.signum() != 0 }
        }.sortedByDescending { it.third.abs() }.take(MOST)
        if (moves.isEmpty()) return null
        val lines = moves.map { (name, amounts, change) ->
            val (a, b) = amounts
            val what = when {
                a == null -> "none in $first, $b in $second"
                b == null -> "$a in $first, none in $second"
                change.signum() > 0 -> "up from $a to $b"
                else -> "down from $a to $b"
            }
            "- **${markdownSafe(name)}**: $what"
        }
        val overall = totals?.let { (a, b) -> overall(first, second, a, b) }
        return (
            listOf(title ?: "What changed most:") + lines + listOfNotNull(
                overall?.let {
                    "\n$it"
                },
            )
            ).joinToString("\n")
    }

    /** Month by month ([months]: name to amount, oldest first): the highest and lowest, and the biggest move. */
    fun months(months: List<Pair<String, String>>): String? {
        val ranked = months.mapNotNull { (name, shown) -> amount(shown)?.let { Triple(name, shown, it) } }
        if (ranked.size < 2 || ranked.size != months.size) return null
        val high = ranked.maxBy { it.third }
        val low = ranked.minBy { it.third }
        val move = ranked.zipWithNext().maxBy { (a, b) -> (b.third - a.third).abs() }
        val (from, to) = move
        val direction = if (to.third > from.third) "up" else "down"
        val extremes = if (ranked.size > 2 && high != low) {
            "Your highest month was ${high.first} at ${high.second}, and your lowest was ${low.first} at ${low.second}. "
        } else {
            ""
        }
        val step = if (from.third.compareTo(to.third) == 0) {
            "${from.first} and ${to.first} came to the same, ${to.second}."
        } else {
            "The biggest change came from ${from.first} to ${to.first}, $direction from ${from.second} to ${to.second}."
        }
        return extremes + step
    }

    /** One period's breakdown ([groups]: name to amount, biggest first): the biggest few. */
    fun biggest(groups: List<Pair<String, String>>): String? {
        val named = groups.filterNot { (name, _) -> name == OTHERS || OTHERS_BUCKET.matches(name.lowercase()) }
            .take(MOST)
        if (named.isEmpty()) return null
        val (top, topAmount) = named.first()
        val rest = named.drop(1).map { (name, shown) -> "${markdownSafe(name)} at $shown" }
        val then = when (rest.size) {
            0 -> ""
            1 -> ", then ${rest[0]}"
            else -> ", then ${rest.dropLast(1).joinToString(", ")} and ${rest.last()}"
        }
        return "${markdownSafe(top)} was the biggest at $topAmount$then."
    }

    /** Two totals compared, from [change] as the result wrote it ("₹3,000 more (33%)"). */
    fun comparison(first: String, second: String, change: String): String = if (change == "the same") {
        "$first and ${inSentence(second)} came to the same."
    } else {
        "$first was $change than ${inSentence(second)}."
    }

    /**
     * A period's name inside a sentence: "This month" → "this month", "Last week" → "last week".
     * A month's or a day's name keeps its capital ("October", "1 Dec – 31 Dec").
     */
    fun inSentence(name: String): String =
        if (name.substringBefore(' ') in COMMON_WORDS) name.replaceFirstChar { it.lowercase() } else name

    private fun overall(first: String, second: String, a: String, b: String): String? {
        val x = amount(a)
        val y = amount(b)
        return when {
            x == null || y == null -> null
            y < x -> "Overall you spent less in $second: $b, against $a in $first."
            y > x -> "Overall you spent more in $second: $b, against $a in $first."
            else -> "Overall it came to the same in both, $a."
        }
    }

    /** The number in a display amount, for ranking only ("₹2,35,792.04" → 235792.04); null for none or "–". */
    private fun amount(shown: String?): BigDecimal? =
        shown?.filter { it.isDigit() || it == '.' }?.trim('.')?.takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()

    /** First words of a period's name that are ordinary words, not names. */
    private val COMMON_WORDS = setOf("This", "Last", "The", "Past", "Previous", "Prev", "Current", "Next", "Recent")

    /** The rows a note names at most. */
    private const val MOST = 3
    const val OTHERS = "Others"
    private val OTHERS_BUCKET = Regex("""\d+ others?""")

    private val EXPLAIN = Regex(
        """\b(explain\w*|why|what (changed|drove|caused)|biggest (change|changes|difference|differences|jump|drop)|""" +
            """main (change|changes|difference|differences)|summari[sz]e|takeaways?|insights?|what stands out)\b""",
    )
}
