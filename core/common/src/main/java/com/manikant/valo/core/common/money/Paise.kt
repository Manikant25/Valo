package com.manikant.valo.core.common.money

/**
 * An amount of Indian rupees, as a whole number of paise (₹1 = 100 paise).
 *
 * Every amount in Valo is a [Long] of paise. Float and Double can't represent most decimal amounts
 * exactly, so they never appear anywhere in the money path, including parsing and display.
 * A Long holds about ±9.2 × 10¹⁶ rupees, so sums of any real ledger can't overflow.
 */
@JvmInline
value class Paise(val value: Long) : Comparable<Paise> {

    val isZero: Boolean get() = value == 0L

    val isNegative: Boolean get() = value < 0L

    operator fun plus(other: Paise): Paise = Paise(value + other.value)

    operator fun minus(other: Paise): Paise = Paise(value - other.value)

    operator fun unaryMinus(): Paise = Paise(-value)

    operator fun times(count: Int): Paise = Paise(value * count)

    override fun compareTo(other: Paise): Int = value.compareTo(other.value)

    override fun toString(): String = "Paise($value)"

    companion object {
        const val PER_RUPEE: Long = 100L

        val Zero = Paise(0L)

        fun ofRupees(rupees: Long): Paise = Paise(rupees * PER_RUPEE)
    }
}

/** Exact total; the order of the amounts never changes the result. */
fun Iterable<Paise>.sum(): Paise = Paise(sumOf { it.value })
