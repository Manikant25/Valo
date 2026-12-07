package com.manikant.valo.core.common.money

/**
 * Screen-reader text for an amount in Indian English (APP_SPEC §11, Accessibility): ₹1,480 is
 * "rupees one thousand four hundred eighty", ₹1,50,000.50 is "rupees one lakh fifty thousand and
 * fifty paise". TalkBack reads "₹1,50,000" digit group by digit group, or as "one hundred fifty
 * thousand", which isn't how an Indian listener says it.
 *
 * Unit names come from the amount's [Currency]. Only the magnitude is spoken. Direction ("spent",
 * "received") is UI copy and gets translated, so callers add it. Hindi number words come with the
 * Hindi screen-reader pass (S6).
 */
object IndianAmountWords {

    /** Indian English puts the unit first, as on a cheque: "rupees one lakh". */
    fun spoken(amount: Money): String {
        val currency = amount.currency
        val magnitude = amount.magnitude()
        val perMajor = currency.minorPerMajor.toULong()
        val major = magnitude / perMajor
        val minor = magnitude % perMajor
        val majorWords = "${currency.majorUnit.plural} ${words(major)}"
        val minorUnit = currency.minorUnit
        return when {
            minor == 0uL || minorUnit == null -> majorWords
            major == 0uL -> "${words(minor)} ${minorUnit.forCount(minor)}"
            else -> "$majorWords and ${words(minor)} ${minorUnit.forCount(minor)}"
        }
    }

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
