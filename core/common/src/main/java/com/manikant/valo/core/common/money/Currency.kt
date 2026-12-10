package com.manikant.valo.core.common.money

/**
 * A currency, described in pure Kotlin so the money code can move to `commonMain` unchanged.
 * `java.util.Currency` is JVM-only and its symbols depend on the platform locale.
 *
 * v1 supports INR only (APP_SPEC §11). Adding a currency means adding a constant here; the
 * formatter and screen-reader words read everything they need from this class.
 */
class Currency(
    /** ISO 4217 code, e.g. "INR". */
    val code: String,
    /** Shown before the amount: "₹1,480". */
    val symbol: String,
    /** Digits after the decimal point: 2 for paise. 0 for currencies without a minor unit. */
    val minorDigits: Int,
    /** English names for the screen-reader text, e.g. rupee / rupees. */
    val majorUnit: UnitName,
    /** English names of the minor unit, e.g. paisa / paise. `null` when [minorDigits] is 0. */
    val minorUnit: UnitName?,
) {
    init {
        require(code.length == ISO_CODE_LENGTH && code.all { it in 'A'..'Z' }) { "Not an ISO 4217 code: $code" }
        require(minorDigits in 0..MAX_MINOR_DIGITS) { "$code: minorDigits must be 0..$MAX_MINOR_DIGITS" }
        require((minorDigits == 0) == (minorUnit == null)) { "$code: name the minor unit exactly when it exists" }
    }

    /** Minor units in one major unit: 100 for INR. */
    val minorPerMajor: Long = (1..minorDigits).fold(1L) { total, _ -> total * DECIMAL_BASE }

    /** Equal by ISO code: there is only one INR. */
    override fun equals(other: Any?): Boolean = other is Currency && other.code == code

    override fun hashCode(): Int = code.hashCode()

    override fun toString(): String = code

    data class UnitName(val singular: String, val plural: String) {
        fun forCount(count: ULong): String = if (count == 1uL) singular else plural
    }

    companion object {
        private const val ISO_CODE_LENGTH = 3
        private const val MAX_MINOR_DIGITS = 4
        private const val DECIMAL_BASE = 10L

        val INR = Currency(
            code = "INR",
            symbol = "₹",
            minorDigits = 2,
            majorUnit = UnitName(singular = "rupee", plural = "rupees"),
            minorUnit = UnitName(singular = "paisa", plural = "paise"),
        )
    }
}
