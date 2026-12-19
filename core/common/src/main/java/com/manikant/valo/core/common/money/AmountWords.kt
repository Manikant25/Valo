package com.manikant.valo.core.common.money

/**
 * Screen-reader text for an amount in English (APP_SPEC §11, Accessibility). TalkBack reads
 * "₹1,50,000" digit group by digit group, or in a numbering the listener may not use, so the
 * amount is spelt out in the [NumberingStyle] it is shown in:
 *
 * - Indian, unit first as on a cheque: "rupees one lakh fifty thousand and fifty paise".
 * - International, unit last: "one million five hundred thousand rupees and fifty paise".
 *
 * Unit names come from the amount's [Currency]. Only the magnitude is spoken. Direction ("spent",
 * "received") is UI copy and gets translated, so callers add it. Hindi number words come with the
 * Hindi screen-reader pass (S6).
 */
object AmountWords {

    fun spoken(amount: Money, style: NumberingStyle): String {
        val currency = amount.currency
        val magnitude = amount.magnitude()
        val perMajor = currency.minorPerMajor.toULong()
        val major = magnitude / perMajor
        val minor = magnitude % perMajor
        val majorWords = when (style) {
            NumberingStyle.Indian -> "${currency.majorUnit.plural} ${words(major, style)}"
            NumberingStyle.International -> "${words(major, style)} ${currency.majorUnit.forCount(major)}"
        }
        val minorUnit = currency.minorUnit
        return when {
            minor == 0uL -> majorWords

            // No English name for the minor unit: the fraction is read as its digits, "point zero five".
            minorUnit == null ->
                "$majorWords point " +
                    minor.toString().padStart(currency.minorDigits, '0').map { ONES[it - '0'] }.joinToString(" ")

            major == 0uL -> "${words(minor, style)} ${minorUnit.forCount(minor)}"

            else -> "$majorWords and ${words(minor, style)} ${minorUnit.forCount(minor)}"
        }
    }

    /** Whole numbers. Amounts beyond the largest scale nest: "one hundred crore", "two thousand billion". */
    internal fun words(number: ULong, style: NumberingStyle): String {
        if (number == 0uL) return "zero"
        val top = style.scales.last()
        val parts = buildList {
            val tops = number / top.size
            if (tops > 0uL) add("${words(tops, style)} ${top.word}")
            var rest = number % top.size
            for (scale in style.scales.dropLast(1).asReversed()) {
                val count = rest / scale.size
                if (count > 0uL) add("${belowThousand(count.toInt())} ${scale.word}")
                rest %= scale.size
            }
            if (rest > 0uL) add(belowThousand(rest.toInt()))
        }
        return parts.joinToString(" ")
    }

    /** 1 to 999, without "and": "four hundred eighty". */
    private fun belowThousand(number: Int): String {
        val hundreds = number / HUNDRED
        val rest = number % HUNDRED
        return listOfNotNull(
            if (hundreds > 0) "${ONES[hundreds]} hundred" else null,
            if (rest > 0) belowHundred(rest) else null,
        ).joinToString(" ")
    }

    private fun belowHundred(number: Int): String = when {
        number < ONES.size -> ONES[number]
        number % TEN == 0 -> TENS[number / TEN]
        else -> "${TENS[number / TEN]} ${ONES[number % TEN]}"
    }

    private const val TEN = 10
    private const val HUNDRED = 100

    private val ONES = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val TENS = listOf(
        "", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety",
    )
}
