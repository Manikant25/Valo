package com.manikant.valo.core.common.money

/**
 * Formats [Money] the Indian way (APP_SPEC §10.8), in pure Kotlin with integer arithmetic only.
 * Platform locales group digits differently across Android versions and devices, so nothing here
 * uses `NumberFormat` or a `Locale`.
 *
 * - Grouping: the last three digits, then pairs: ₹1,50,000 and ₹2,30,00,000.
 * - Minor units only when non-zero, with the currency's digits: ₹1,480 and ₹1,480.05.
 * - Compact, from one lakh up, rounded half up to one decimal: ₹1.5L, ₹2.3Cr. Below a lakh it
 *   is the same as the full format, so small amounts never lose precision.
 * - Signs per [AmountKind]: −₹450, +₹2,000, ↔ ₹10,000. The minus is U+2212, not a hyphen.
 */
object IndianMoneyFormat {

    const val MINUS = "−"
    const val PLUS = "+"
    const val TRANSFER = "↔"

    fun format(amount: Money, kind: AmountKind = AmountKind.Neutral, compact: Boolean = false): String {
        val magnitude = amount.magnitude()
        val currency = amount.currency
        val digits = if (compact) compactDigits(magnitude, currency) else fullDigits(magnitude, currency)
        val body = currency.symbol + digits
        val zero = magnitude == 0uL
        return when (kind) {
            AmountKind.Debit -> if (zero) body else MINUS + body
            AmountKind.Credit -> if (zero) body else PLUS + body
            AmountKind.Transfer -> "$TRANSFER $body"
            AmountKind.Neutral -> if (amount.isNegative) MINUS + body else body
        }
    }

    private fun fullDigits(minor: ULong, currency: Currency): String {
        val perMajor = currency.minorPerMajor.toULong()
        val major = groupIndian(minor / perMajor)
        val fraction = minor % perMajor
        return if (fraction == 0uL) major else "$major.${fraction.toString().padStart(currency.minorDigits, '0')}"
    }

    private fun compactDigits(minor: ULong, currency: Currency): String {
        val perMajor = currency.minorPerMajor.toULong()
        val lakh = LAKH * perMajor
        val tenthsOfLakh = roundedTenths(minor, lakh)
        return when {
            minor < lakh -> fullDigits(minor, currency)

            // 99.95 lakh rounds to 100.0 lakh, which reads better as 1 crore.
            tenthsOfLakh < LAKHS_PER_CRORE * TENTHS -> tenths(tenthsOfLakh) + "L"

            else -> tenths(roundedTenths(minor, CRORE * perMajor)) + "Cr"
        }
    }

    /** [minor] in tenths of [unit], rounded half up. Can't overflow: [minor] is at most 2⁶³. */
    private fun roundedTenths(minor: ULong, unit: ULong): ULong {
        val tenth = unit / TENTHS
        return (minor + tenth / 2uL) / tenth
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

    private const val LAKHS_PER_CRORE = 100uL
    private const val TENTHS = 10uL
    private const val LAST_GROUP = 3

    /** One lakh, in major units. */
    private const val LAKH = 100_000uL

    /** One crore, in major units. */
    private const val CRORE = 10_000_000uL
}
