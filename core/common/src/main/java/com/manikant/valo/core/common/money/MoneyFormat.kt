package com.manikant.valo.core.common.money

/**
 * Formats [Money] for display (APP_SPEC §10.8), in pure Kotlin with integer arithmetic only.
 * Platform locales group digits differently across Android versions and devices, so nothing here
 * uses `NumberFormat` or a `Locale`: the caller passes the [NumberingStyle].
 *
 * - Grouping by style: ₹1,50,000 ([NumberingStyle.Indian]) or ₹1,500,000 ([NumberingStyle.International]).
 * - Minor units only when non-zero, with the currency's digits: ₹1,480 and ₹1,480.05.
 * - Compact from the style's first compact unit up, rounded half up to one decimal: ₹1.5L, ₹2.3Cr,
 *   or ₹1.5K, ₹2.3M. Below that unit it equals the full format, so small amounts lose nothing.
 * - Signs per [AmountKind]: −₹450, +₹2,000, ↔ ₹10,000. The minus is U+2212, not a hyphen.
 */
object MoneyFormat {

    const val MINUS = "−"
    const val PLUS = "+"
    const val TRANSFER = "↔"

    fun format(
        amount: Money,
        style: NumberingStyle,
        kind: AmountKind = AmountKind.Neutral,
        compact: Boolean = false,
    ): String {
        val magnitude = amount.magnitude()
        val currency = amount.currency
        val digits = if (compact) compactDigits(magnitude, currency, style) else fullDigits(magnitude, currency, style)
        val body = currency.symbol + digits
        val zero = magnitude == 0uL
        return when (kind) {
            AmountKind.Debit -> if (zero) body else MINUS + body
            AmountKind.Credit -> if (zero) body else PLUS + body
            AmountKind.Transfer -> "$TRANSFER $body"
            AmountKind.Neutral -> if (amount.isNegative) MINUS + body else body
        }
    }

    private fun fullDigits(minor: ULong, currency: Currency, style: NumberingStyle): String {
        val perMajor = currency.minorPerMajor.toULong()
        val major = group(minor / perMajor, style)
        val fraction = minor % perMajor
        return if (fraction == 0uL) major else "$major.${fraction.toString().padStart(currency.minorDigits, '0')}"
    }

    /**
     * Uses the largest compact unit the rounded value doesn't outgrow: 99.95 lakh rounds to
     * 100.0 lakh, which reads better as 1 crore, and 999.95K as 1M.
     */
    private fun compactDigits(minor: ULong, currency: Currency, style: NumberingStyle): String {
        val perMajor = currency.minorPerMajor.toULong()
        val scales = style.compactScales
        if (minor < scales.first().size * perMajor) return fullDigits(minor, currency, style)
        val index = scales.indices.first { i ->
            val next = scales.getOrNull(i + 1)
            next == null || roundedTenths(minor, scales[i].size * perMajor) < next.size / scales[i].size * TENTHS
        }
        val scale = scales[index]
        return tenths(roundedTenths(minor, scale.size * perMajor), style) + scale.compactSuffix.orEmpty()
    }

    /** [minor] in tenths of [unit], rounded half up. Can't overflow: [minor] is at most 2⁶³. */
    private fun roundedTenths(minor: ULong, unit: ULong): ULong {
        val tenth = unit / TENTHS
        return (minor + tenth / 2uL) / tenth
    }

    private fun tenths(value: ULong, style: NumberingStyle): String {
        val whole = group(value / TENTHS, style)
        val decimal = value % TENTHS
        return if (decimal == 0uL) whole else "$whole.$decimal"
    }

    /** The last three digits, then groups of the style's size: 12,34,567 or 1,234,567. */
    internal fun group(number: ULong, style: NumberingStyle): String {
        val digits = number.toString()
        if (digits.length <= LAST_GROUP) return digits
        val head = digits.dropLast(LAST_GROUP)
        val groups = head.reversed().chunked(style.leadingGroupSize).joinToString(",").reversed()
        return "$groups,${digits.takeLast(LAST_GROUP)}"
    }

    private const val TENTHS = 10uL
    private const val LAST_GROUP = 3
}
