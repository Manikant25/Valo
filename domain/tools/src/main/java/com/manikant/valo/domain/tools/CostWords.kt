package com.manikant.valo.domain.tools

import com.manikant.valo.domain.engines.CostType

/**
 * The cost type a question about avoidable costs names, in English or Hinglish: "markup fees",
 * "forex charges", "interest", "late fee", "byaj". `null` when it names none, or several.
 */
internal object CostWords {

    private val WORDS: List<Pair<CostType, Regex>> = listOf(
        CostType.FX_MARKUP to Regex("""\b(markup|mark-up|forex|foreign currency|cross[- ]currency|fx)\b"""),
        CostType.LATE_FEE to Regex("""\blate (fee|fees|payment|charges?)\b"""),
        CostType.INTEREST to Regex("""\b(interest|finance charges?|byaj)\b"""),
        CostType.CONVENIENCE_FEE to Regex("""\b(convenience|surcharge)"""),
        CostType.CARD_FEE to Regex("""\b(annual fee|joining fee|over-?limit)"""),
    )

    fun named(question: String): CostType? {
        val text = question.lowercase()
        return WORDS.filter { (_, words) -> words.containsMatchIn(text) }.map { it.first }.singleOrNull()
    }
}
