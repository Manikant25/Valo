package com.manikant.valo.core.model.fx

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate

/**
 * The exchange rate from [from] to [to] on [date]: one major unit of [from] (one dollar) is worth
 * [numerator] ÷ [denominator] major units of [to] (rupees). The rate is an exact fraction of two
 * Longs, kept in lowest terms, never a Float or Double: a published "83.2150" is 16643/200.
 *
 * **Rounding** ([convert]): the exact converted value is rounded once, to the nearest minor unit
 * of [to], with an exact half going to the even neighbour (banker's rounding), so halves don't
 * drift a long ledger's totals upwards. Rounding is symmetric (`convert(-x) == -convert(x)`), so a
 * purchase and its refund on the same day still cancel exactly in the home currency.
 * Totals convert each amount on its own day and then add the converted amounts; they never
 * convert a sum, so a total is always the sum of the lines shown for it.
 *
 * Arithmetic is exact integer arithmetic; a conversion too large for a Long throws
 * [ArithmeticException] instead of wrapping around.
 */
class FxRate private constructor(
    val from: Currency,
    val to: Currency,
    val date: LocalDate,
    val numerator: Long,
    val denominator: Long,
) {
    /** The minor-unit fraction: to-minor = from-minor × [minorNumerator] ÷ [minorDenominator], in lowest terms. */
    private val minorNumerator: Long
    private val minorDenominator: Long

    init {
        require(from != to) { "A rate needs two currencies, got ${from.code} twice" }
        val scaledUp = Exact.multiply(numerator, to.minorPerMajor)
        val scaledDown = Exact.multiply(denominator, from.minorPerMajor)
        val divisor = gcd(scaledUp, scaledDown)
        minorNumerator = scaledUp / divisor
        minorDenominator = scaledDown / divisor
    }

    /** [amount] (in [from]) in [to], rounded half to even to [to]'s minor unit. */
    fun convert(amount: Money): Money {
        require(amount.currency == from) { "This rate converts ${from.code}, not ${amount.currency.code}" }
        return Money(Exact.multiplyDivideRounded(amount.minor, minorNumerator, minorDenominator), to)
    }

    /** The same rate the other way round: [to] → [from] on the same [date], still exact. */
    fun inverse(): FxRate = FxRate(to, from, date, denominator, numerator)

    override fun equals(other: Any?): Boolean = other is FxRate && other.from == from && other.to == to &&
        other.date == date && other.numerator == numerator && other.denominator == denominator

    override fun hashCode(): Int = listOf(from, to, date, numerator, denominator).hashCode()

    override fun toString(): String = "FxRate(1 ${from.code} = $numerator/$denominator ${to.code} on $date)"

    companion object {
        /** One major unit of [from] = [numerator] ÷ [denominator] of [to] on [date]; both must be positive. */
        fun of(from: Currency, to: Currency, date: LocalDate, numerator: Long, denominator: Long = 1L): FxRate {
            require(numerator > 0L && denominator > 0L) { "A rate must be positive: $numerator/$denominator" }
            val divisor = gcd(numerator, denominator)
            return FxRate(from, to, date, numerator / divisor, denominator / divisor)
        }

        /**
         * A rate written as a plain positive decimal, the way rate tables publish it: "83.2150",
         * "0.0120", "1". Read digit by digit into a fraction, never through a Double.
         */
        fun parse(from: Currency, to: Currency, date: LocalDate, decimal: String): FxRate {
            val match = requireNotNull(DECIMAL.matchEntire(decimal.trim())) { "Not a decimal rate: $decimal" }
            val whole = match.groupValues[1]
            val fraction = match.groupValues[2]
            require(whole.length + fraction.length <= MAX_DIGITS) { "Too many digits in a rate: $decimal" }
            val numerator = (whole + fraction).toLong()
            val denominator = (1..fraction.length).fold(1L) { power, _ -> power * DECIMAL_BASE }
            return of(from, to, date, numerator, denominator)
        }

        private const val MAX_DIGITS = 18
        private const val DECIMAL_BASE = 10L
        private val DECIMAL = Regex("^([0-9]+)(?:\\.([0-9]+))?$")

        private tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
    }
}

/** Overflow-checked integer arithmetic for conversions, in pure Kotlin. */
internal object Exact {

    fun multiply(a: Long, b: Long): Long {
        require(a >= 0L && b >= 0L)
        if (a != 0L && b > Long.MAX_VALUE / a) throw ArithmeticException("FX overflow: $a × $b")
        return a * b
    }

    /**
     * [value] × [numerator] ÷ [denominator] (both positive), rounded half to even, without
     * an intermediate overflow: the quotient and the remainder of [value] ÷ [denominator] are
     * scaled separately.
     */
    fun multiplyDivideRounded(value: Long, numerator: Long, denominator: Long): Long {
        val negative = value < 0L
        val magnitude = if (negative) (-(value + 1L)).toULong() + 1uL else value.toULong()
        val n = numerator.toULong()
        val d = denominator.toULong()
        val quotient = magnitude / d
        val remainder = magnitude % d
        val whole = timesU(quotient, n)
        val scaledRemainder = timesU(remainder, n)
        var result = plusU(whole, scaledRemainder / d)
        val left = scaledRemainder % d
        val pastHalf = left > d - left
        val half = left == d - left
        if (pastHalf || (half && result % 2uL == 1uL)) result = plusU(result, 1uL)
        val limit = if (negative) Long.MAX_VALUE.toULong() + 1uL else Long.MAX_VALUE.toULong()
        if (result > limit) throw ArithmeticException("FX overflow converting $value")
        return if (negative) (0uL - result).toLong() else result.toLong()
    }

    private fun timesU(a: ULong, b: ULong): ULong {
        if (a != 0uL && b > ULong.MAX_VALUE / a) throw ArithmeticException("FX overflow: $a × $b")
        return a * b
    }

    private fun plusU(a: ULong, b: ULong): ULong {
        if (a > ULong.MAX_VALUE - b) throw ArithmeticException("FX overflow: $a + $b")
        return a + b
    }
}
