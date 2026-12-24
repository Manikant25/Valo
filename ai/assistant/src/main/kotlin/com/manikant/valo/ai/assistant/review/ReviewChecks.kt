package com.manikant.valo.ai.assistant.review

import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.GroundingChecker
import com.manikant.valo.ai.assistant.SafetyGate
import com.manikant.valo.domain.review.MonthlyReview

/**
 * What a model rewrite of the monthly review must pass before it is shown, in this order:
 * 1. Not blank, and at most [MonthlyReviewWriter.MAX_WORDS] words.
 * 2. No advice: the [SafetyGate] passes it, and it has none of [ADVICE]'s phrasings ("you should",
 *    "consider", "try to") unless a fact itself says it.
 * 3. Every number comes from the facts ([GroundingChecker], by value: "₹1,200" matches "1200").
 * 4. Every name comes from the facts: a capitalised word inside a sentence must be one of the
 *    facts' words (or a month or day name), and a sentence's first word must be a fact's word or
 *    a common opening ([OPENINGS]). So a merchant, a category or a place the model invented fails,
 *    and so does a name the facts don't have, even a real one.
 */
internal object ReviewChecks {

    fun check(text: String, review: MonthlyReview, gate: SafetyGate): ReviewFallback? {
        val sources = review.sources
        return when {
            text.isBlank() -> ReviewFallback.BLANK
            words(text).size > MonthlyReviewWriter.MAX_WORDS -> ReviewFallback.TOO_LONG
            advises(text, sources, gate) -> ReviewFallback.ADVICE
            !GroundingChecker.check(text, sources).grounded -> ReviewFallback.UNGROUNDED
            unknownNames(text, sources).isNotEmpty() -> ReviewFallback.UNKNOWN_NAME
            else -> null
        }
    }

    /** The reply as one paragraph: trimmed, without wrapping quotes, whitespace collapsed. */
    fun clean(reply: String): String = reply.trim().removeSurrounding("\"").trim().replace(SPACES, " ")

    private fun advises(text: String, sources: List<String>, gate: SafetyGate): Boolean {
        if (gate.check(text) != GateVerdict.Pass) return true
        val facts = sources.joinToString(" ").lowercase()
        return ADVICE.findAll(text).any { it.value.lowercase() !in facts }
    }

    /** Capitalised words that no fact has, as written. */
    fun unknownNames(text: String, sources: List<String>): List<String> {
        val known = sources.flatMap(::words).toSet() + CALENDAR
        val lower = known.map { it.lowercase() }.toSet() + OPENINGS
        return SENTENCE_END.split(text).flatMap { sentence ->
            words(sentence).mapIndexedNotNull { index, word ->
                val capitalised = word.first().isUpperCase()
                when {
                    index == 0 -> word.takeIf { it.lowercase() !in lower }
                    capitalised -> word.takeIf { it !in known }
                    else -> null
                }
            }
        }
    }

    private fun words(text: String): List<String> = WORD.findAll(text).map { it.value }.toList()

    private val SPACES = Regex("""\s+""")
    private val SENTENCE_END = Regex("""(?<=[.!?;:])\s+""")

    /** Letters, with the apostrophes and hyphens inside a word ("October's", "pay-later"). */
    private val WORD = Regex("""\p{L}+(?:['’\-]\p{L}+)*""")

    private val ADVICE = Regex(
        """\b(?:you\s+(?:should|could|might\s+want|may\s+want|need\s+to|must)|consider\w*|try\s+to|""" +
            """recommend\w*|suggest\w*|make\s+sure|it'?s\s+(?:a\s+)?(?:good|wise|smart)\s+idea|cut\s+back|""" +
            """keep\s+an\s+eye|aim\s+(?:to|for)|invest\w*|save\s+more|spend\s+less)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Month and day names, full and short, and the app's name. */
    private val CALENDAR: Set<String> = setOf(
        "January", "February", "March", "April", "May", "June", "July", "August", "September", "October",
        "November", "December", "Jan", "Feb", "Mar", "Apr", "Jun", "Jul", "Aug", "Sep", "Sept", "Oct", "Nov",
        "Dec", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday", "Valo", "I",
    )

    /** Words a sentence of the rewrite may open with though no fact has them, lowercase. */
    private val OPENINGS: Set<String> = setOf(
        "a", "about", "after", "all", "also", "altogether", "and", "as", "at", "both", "but", "by", "compared",
        "during", "each", "even", "for", "from", "here", "here's", "however", "i", "in", "it", "its", "it's",
        "last", "looking", "meanwhile", "most", "much", "nothing", "of", "on", "overall", "over", "plus",
        "since", "so", "some", "spending", "that", "the", "then", "there", "there's", "these", "this", "to",
        "together", "two", "three", "what", "when", "while", "with", "you", "your", "you've", "you're", "where",
        "one", "money", "month", "still", "just", "otherwise",
    )
}
