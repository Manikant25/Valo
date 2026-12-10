package com.manikant.valo.core.common.money

/**
 * Reads an amount written by a person or a bank into [Money], with integer arithmetic only: the
 * text is never turned into a Float or Double on the way.
 *
 * Accepts:
 * - Plain digits or correctly grouped digits, in either style: `123456.78`, `1,23,456.78`,
 *   `123,456.78`. A comma that doesn't fit either grouping (`1,5`, `12,34`) is rejected, so a
 *   decimal comma is never misread as a thousands separator.
 * - Up to the currency's minor digits after a `.`; extra digits only when they are zeros (`450.500`).
 * - An optional currency marker before or after the digits: the symbol, the ISO code, and for INR
 *   also `Rs`, `Rs.` and `/-` (`Rs. 1,200/-`), with or without a space.
 * - A sign: `-`, `−` (U+2212) or `+`, before or after the currency marker, or accounting
 *   parentheses `(1,200.00)` for a negative amount.
 *
 * Returns `null` for anything else instead of guessing. Statement-specific markers (`Dr`/`Cr`)
 * and quick-add shorthand (`5k`) are the caller's job.
 */
object MoneyParser {

    fun parse(text: String, currency: Currency): Money? {
        val signed = splitSign(text, currency) ?: return null
        return minorUnits(signed.digits, currency)?.let { toMoney(it, signed.negative, currency) }
    }

    private class Signed(val negative: Boolean, val digits: String)

    /** Separates the sign and currency markers from the digits; `null` for a sign inside parentheses. */
    private fun splitSign(text: String, currency: Currency): Signed? {
        var rest = text.trim()
        val parenthesised = rest.length >= 2 && rest.first() == '(' && rest.last() == ')'
        if (parenthesised) rest = rest.substring(1, rest.length - 1).trim()
        rest = stripSuffix(rest, currency)
        val leadingSign = signOf(rest.firstOrNull())
        if (leadingSign != null) rest = rest.substring(1).trimStart()
        rest = stripPrefix(rest, currency)
        val innerSign = if (leadingSign == null) signOf(rest.firstOrNull()) else null
        if (innerSign != null) rest = rest.substring(1)
        val sign = leadingSign ?: innerSign
        return when {
            parenthesised && sign != null -> null
            else -> Signed(negative = parenthesised || sign == Sign.MINUS, digits = rest)
        }
    }

    private enum class Sign { PLUS, MINUS }

    private fun signOf(char: Char?): Sign? = when (char) {
        '-', '−' -> Sign.MINUS
        '+' -> Sign.PLUS
        else -> null
    }

    private fun markers(currency: Currency): List<String> = buildList {
        add(currency.symbol)
        add(currency.code)
        if (currency == Currency.INR) addAll(listOf("Rs.", "Rs", "₨"))
    }

    private fun stripPrefix(text: String, currency: Currency): String {
        val marker = markers(currency).firstOrNull { text.startsWith(it, ignoreCase = true) } ?: return text
        return text.substring(marker.length).trimStart()
    }

    private fun stripSuffix(text: String, currency: Currency): String {
        var rest = text
        if (currency == Currency.INR && rest.endsWith("/-")) rest = rest.dropLast(2).trimEnd()
        val marker = markers(currency).firstOrNull { rest.endsWith(it, ignoreCase = true) } ?: return rest
        return rest.dropLast(marker.length).trimEnd()
    }

    /** Minor units of an unsigned amount, or `null` if it isn't a well-formed amount or overflows. */
    private fun minorUnits(text: String, currency: Currency): ULong? {
        val match = AMOUNT.matchEntire(text) ?: return null
        val whole = match.groupValues[1]
        val fraction = match.groupValues[2]
        val wellFormed = isGroupedWhole(whole) && fraction.drop(currency.minorDigits).all { it == '0' }
        val major = digitsToULong(whole.replace(",", "")).takeIf { wellFormed }
        val minor = digitsToULong(fraction.take(currency.minorDigits).padEnd(currency.minorDigits, '0'))
        val perMajor = currency.minorPerMajor.toULong()
        return if (major != null && minor != null && major <= (ULong.MAX_VALUE - minor) / perMajor) {
            major * perMajor + minor
        } else {
            null
        }
    }

    private fun isGroupedWhole(whole: String): Boolean =
        PLAIN.matches(whole) || INTERNATIONAL.matches(whole) || INDIAN.matches(whole)

    private fun digitsToULong(digits: String): ULong? {
        var value = 0uL
        for (char in digits) {
            val digit = (char - '0').toULong()
            if (value > (ULong.MAX_VALUE - digit) / DECIMAL_BASE) return null
            value = value * DECIMAL_BASE + digit
        }
        return value
    }

    private fun toMoney(minor: ULong, negative: Boolean, currency: Currency): Money? = when {
        !negative && minor <= Long.MAX_VALUE.toULong() -> Money(minor.toLong(), currency)
        negative && minor <= Long.MAX_VALUE.toULong() -> Money(-minor.toLong(), currency)
        negative && minor == Long.MAX_VALUE.toULong() + 1uL -> Money(Long.MIN_VALUE, currency)
        else -> null
    }

    private const val DECIMAL_BASE = 10uL

    /** Whole part (digits and commas, checked separately) and an optional non-empty fraction. */
    private val AMOUNT = Regex("^([0-9,]+)(?:\\.([0-9]+))?$")
    private val PLAIN = Regex("^[0-9]+$")
    private val INTERNATIONAL = Regex("^[0-9]{1,3}(,[0-9]{3})+$")
    private val INDIAN = Regex("^[0-9]{1,2}(,[0-9]{2})*,[0-9]{3}$")
}
