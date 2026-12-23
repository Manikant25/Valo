package com.manikant.valo.core.common.money

/**
 * An amount of money: a whole number of the currency's minor units (cents, paise, fils; whole
 * yen for JPY) in a [Long].
 *
 * Float and Double can't represent most decimal amounts exactly, so they never appear anywhere in
 * the money path, including parsing, conversion and display. A Long holds about ±9.2 × 10¹⁶
 * major units of a two-digit currency, so sums of any real ledger can't overflow; if one ever
 * did, the arithmetic throws [ArithmeticException] instead of wrapping around.
 *
 * Arithmetic and comparison need both amounts in the same currency. Mixing currencies is a bug,
 * so it fails loudly with [CurrencyMismatchException] instead of adding the numbers: amounts in
 * different currencies are combined only by converting them first (`core.model.fx.FxConverter`).
 */
data class Money(val minor: Long, val currency: Currency) : Comparable<Money> {

    val isZero: Boolean get() = minor == 0L

    val isNegative: Boolean get() = minor < 0L

    operator fun plus(other: Money): Money = Money(addExact(minor, sameCurrency(other).minor), currency)

    operator fun minus(other: Money): Money = Money(subtractExact(minor, sameCurrency(other).minor), currency)

    operator fun unaryMinus(): Money = Money(subtractExact(0L, minor), currency)

    operator fun times(count: Int): Money = Money(multiplyExact(minor, count.toLong()), currency)

    override fun compareTo(other: Money): Int = minor.compareTo(sameCurrency(other).minor)

    override fun toString(): String = "Money($minor ${currency.code} minor units)"

    private fun sameCurrency(other: Money): Money {
        if (other.currency != currency) throw CurrencyMismatchException(currency, other.currency)
        return other
    }

    companion object {
        fun zero(currency: Currency): Money = Money(0L, currency)

        /** Whole major units: `ofMajor(450, INR)` is ₹450, `ofMajor(450, JPY)` is ¥450. */
        fun ofMajor(major: Long, currency: Currency): Money =
            Money(multiplyExact(major, currency.minorPerMajor), currency)
    }
}

/** Two amounts in different currencies were added, subtracted or compared without converting one. */
class CurrencyMismatchException(val expected: Currency, val actual: Currency) :
    IllegalArgumentException("Can't combine ${expected.code} with ${actual.code}")

/**
 * Exact total in [currency]; the order of the amounts never changes the result. The currency is
 * explicit so an empty list still has one, and every amount must be in it.
 */
fun Iterable<Money>.sum(currency: Currency): Money = fold(Money.zero(currency)) { total, amount -> total + amount }

/** The absolute value in minor units, exact even for `Long.MIN_VALUE`, whose negation doesn't fit in a Long. */
internal fun Money.magnitude(): ULong = if (minor < 0L) (-minor).toULong() else minor.toULong()

// Overflow-checked Long arithmetic in pure Kotlin (Math.addExact and friends are JVM-only). The
// messages leave the amounts out: an exception's message can end up in a crash log.

private fun addExact(a: Long, b: Long): Long {
    val sum = a + b
    if ((a xor sum) and (b xor sum) < 0L) throw ArithmeticException("Money overflow in an addition")
    return sum
}

private fun subtractExact(a: Long, b: Long): Long {
    val difference = a - b
    if ((a xor b) and (a xor difference) < 0L) throw ArithmeticException("Money overflow in a subtraction")
    return difference
}

internal fun multiplyExact(a: Long, b: Long): Long {
    val product = a * b
    val overflow = (a != 0L && (product / a != b || (a == -1L && b == Long.MIN_VALUE))) ||
        (b == -1L && a == Long.MIN_VALUE)
    if (overflow) throw ArithmeticException("Money overflow in a multiplication")
    return product
}
