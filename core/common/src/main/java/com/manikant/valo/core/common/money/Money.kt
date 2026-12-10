package com.manikant.valo.core.common.money

/**
 * An amount of money: a whole number of the currency's minor units (paise for INR) in a [Long].
 *
 * Float and Double can't represent most decimal amounts exactly, so they never appear anywhere in
 * the money path, including parsing and display. A Long holds about ±9.2 × 10¹⁶ rupees, so sums
 * of any real ledger can't overflow. Arithmetic and comparison need both amounts in the same
 * currency; mixing currencies is a bug, so it fails loudly instead of converting.
 */
data class Money(val minor: Long, val currency: Currency) : Comparable<Money> {

    val isZero: Boolean get() = minor == 0L

    val isNegative: Boolean get() = minor < 0L

    operator fun plus(other: Money): Money = Money(minor + sameCurrency(other).minor, currency)

    operator fun minus(other: Money): Money = Money(minor - sameCurrency(other).minor, currency)

    operator fun unaryMinus(): Money = Money(-minor, currency)

    operator fun times(count: Int): Money = Money(minor * count, currency)

    override fun compareTo(other: Money): Int = minor.compareTo(sameCurrency(other).minor)

    override fun toString(): String = "Money($minor ${currency.code} minor units)"

    private fun sameCurrency(other: Money): Money {
        require(other.currency == currency) { "Can't combine ${currency.code} with ${other.currency.code}" }
        return other
    }

    companion object {
        fun zero(currency: Currency): Money = Money(0L, currency)

        /** Whole major units: `ofMajor(450, INR)` is ₹450. */
        fun ofMajor(major: Long, currency: Currency): Money = Money(major * currency.minorPerMajor, currency)
    }
}

/**
 * Exact total in [currency]; the order of the amounts never changes the result. The currency is
 * explicit so an empty list still has one, and every amount must be in it.
 */
fun Iterable<Money>.sum(currency: Currency): Money = fold(Money.zero(currency)) { total, amount -> total + amount }

/** The absolute value in minor units, exact even for `Long.MIN_VALUE`, whose negation doesn't fit in a Long. */
internal fun Money.magnitude(): ULong = if (minor < 0L) (-minor).toULong() else minor.toULong()
