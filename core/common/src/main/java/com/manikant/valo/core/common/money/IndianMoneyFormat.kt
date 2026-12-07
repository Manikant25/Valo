package com.manikant.valo.core.common.money

/**
 * Formats [Paise] the Indian way (APP_SPEC §10.8), in pure Kotlin with integer arithmetic only.
 * Platform locales group digits differently across Android versions and devices, so nothing here
 * uses `NumberFormat` or a `Locale`.
 *
 * - Grouping: the last three digits, then pairs: ₹1,50,000 and ₹2,30,00,000.
 * - Paise only when non-zero, always two digits: ₹1,480 and ₹1,480.05.
 * - Compact, from one lakh up, rounded half up to one decimal: ₹1.5L, ₹2.3Cr. Below a lakh it
 *   is the same as the full format, so small amounts never lose precision.
 * - Signs per [AmountKind]: −₹450, +₹2,000, ↔ ₹10,000. The minus is U+2212, not a hyphen.
 */
object IndianMoneyFormat {

    const val RUPEE = "₹"
    const val MINUS = "−"
    const val PLUS = "+"
    const val TRANSFER = "↔"

    fun format(amount: Paise, kind: AmountKind = AmountKind.Neutral, compact: Boolean = false): String {
        val magnitude = amount.magnitude()
        val body = RUPEE + if (compact) compactDigits(magnitude) else fullDigits(magnitude)
        val zero = magnitude == 0uL
        return when (kind) {
            AmountKind.Debit -> if (zero) body else MINUS + body
            AmountKind.Credit -> if (zero) body else PLUS + body
            AmountKind.Transfer -> "$TRANSFER $body"
            AmountKind.Neutral -> if (amount.isNegative) MINUS + body else body
        }
    }

    private fun fullDigits(paise: ULong): String {
        val rupees = groupIndian(paise / PAISE_PER_RUPEE)
        val fraction = paise % PAISE_PER_RUPEE
        return if (fraction == 0uL) rupees else "$rupees.${fraction.toString().padStart(2, '0')}"
    }

    private fun compactDigits(paise: ULong): String {
        val tenthsOfLakh = roundedTenths(paise, LAKH)
        return when {
            paise < LAKH -> fullDigits(paise)

            // 99.95 lakh rounds to 100.0 lakh, which reads better as 1 crore.
            tenthsOfLakh < LAKHS_PER_CRORE * TENTHS -> tenths(tenthsOfLakh) + "L"

            else -> tenths(roundedTenths(paise, CRORE)) + "Cr"
        }
    }

    /** [paise] in tenths of [unit], rounded half up. Can't overflow: [paise] is at most 2⁶³. */
    private fun roundedTenths(paise: ULong, unit: ULong): ULong {
        val tenth = unit / TENTHS
        return (paise + tenth / 2uL) / tenth
    }

    private fun tenths(value: ULong): String {
        val whole = groupIndian(value / TENTHS)
        val decimal = value % TENTHS
        return if (decimal == 0uL) whole else "$whole.$decimal"
    }

    /** 1234567 → "12,34,567": the last three digits, then pairs. */
    internal fun groupIndian(number: ULong): String {
        val digits = number.toString()
        if (digits.length <= LAST_GROUP) return digits
        val head = digits.dropLast(LAST_GROUP)
        val pairs = head.reversed().chunked(2).joinToString(",").reversed()
        return "$pairs,${digits.takeLast(LAST_GROUP)}"
    }

    private const val PAISE_PER_RUPEE = 100uL
    private const val LAKHS_PER_CRORE = 100uL
    private const val TENTHS = 10uL
    private const val LAST_GROUP = 3

    /** One lakh rupees, in paise. */
    private const val LAKH = 10_000_000uL

    /** One crore rupees, in paise. */
    private const val CRORE = 1_000_000_000uL
}

/** The absolute value, exact even for `Long.MIN_VALUE`, whose negation doesn't fit in a Long. */
internal fun Paise.magnitude(): ULong = if (value < 0L) (-value).toULong() else value.toULong()
