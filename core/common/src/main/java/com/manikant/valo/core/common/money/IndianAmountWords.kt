package com.manikant.valo.core.common.money

/**
 * Screen-reader text for an amount in Indian English (APP_SPEC §11, Accessibility): ₹1,480 is
 * "rupees one thousand four hundred eighty", ₹1,50,000.50 is "rupees one lakh fifty thousand and
 * fifty paise". TalkBack reads "₹1,50,000" digit group by digit group, or as "one hundred fifty
 * thousand", which isn't how an Indian listener says it.
 *
 * Only the magnitude is spoken. Direction ("spent", "received") is UI copy and gets translated,
 * so callers add it. Hindi number words come with the Hindi screen-reader pass (S6).
 */
object IndianAmountWords {

    fun spoken(amount: Paise): String {
        val magnitude = amount.magnitude()
        val rupees = magnitude / 100uL
        val paise = magnitude % 100uL
        return when {
            paise == 0uL -> "rupees ${words(rupees)}"
            rupees == 0uL -> paiseWords(paise)
            else -> "rupees ${words(rupees)} and ${paiseWords(paise)}"
        }
    }

    private fun paiseWords(paise: ULong) = words(paise) + if (paise == 1uL) " paisa" else " paise"

    /** Whole numbers in the Indian system. Amounts of a hundred crore and more nest: "one hundred crore". */
    internal fun words(number: ULong): String {
        if (number == 0uL) return "zero"
        val parts = buildList {
            val crores = number / CRORE
            if (crores > 0uL) add(words(crores) + " crore")
            val belowCrore = number % CRORE
            addScale(belowCrore / LAKH, "lakh")
            addScale(belowCrore % LAKH / THOUSAND, "thousand")
            addScale(belowCrore % THOUSAND / HUNDRED, "hundred")
            val belowHundred = (belowCrore % HUNDRED).toInt()
            if (belowHundred > 0) add(belowHundredWords(belowHundred))
        }
        return parts.joinToString(" ")
    }

    private fun MutableList<String>.addScale(count: ULong, scale: String) {
        if (count > 0uL) add("${belowHundredWords(count.toInt())} $scale")
    }

    private fun belowHundredWords(number: Int): String = when {
        number < ONES.size -> ONES[number]
        number % TEN == 0 -> TENS[number / TEN]
        else -> "${TENS[number / TEN]} ${ONES[number % TEN]}"
    }

    private const val TEN = 10
    private const val HUNDRED = 100uL
    private const val THOUSAND = 1_000uL
    private const val LAKH = 100_000uL
    private const val CRORE = 10_000_000uL

    private val ONES = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val TENS = listOf(
        "", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety",
    )
}
