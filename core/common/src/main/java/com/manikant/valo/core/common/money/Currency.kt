package com.manikant.valo.core.common.money

/**
 * A currency, described in pure Kotlin so the money code can move to `commonMain` unchanged.
 * `java.util.Currency` is JVM-only and its symbols depend on the platform locale.
 *
 * Every active ISO 4217 code is known ([of], [forCode]), with its minor units from the standard:
 * 2 for most currencies, 0 for JPY or KRW, 3 for KWD, BHD or OMR, 4 for CLF. Constructing a
 * currency whose code is in the standard with any other number of minor digits fails, so a
 * yen can never carry cents.
 *
 * The symbol and English unit names are display data. A few dozen widely used currencies have
 * them; the rest show their ISO code as the symbol and are read out by code. Locale-aware
 * symbols and names come with the locale formatting work.
 */
class Currency(
    /** ISO 4217 code, e.g. "INR". */
    val code: String,
    /** Shown before the amount: "₹1,480". */
    val symbol: String,
    /** Digits after the decimal point, per ISO 4217: 2 for paise or cents, 0 for yen, 3 for fils. */
    val minorDigits: Int,
    /** English names for the screen-reader text, e.g. rupee / rupees. */
    val majorUnit: UnitName,
    /**
     * English names of the minor unit, e.g. paisa / paise. Always `null` when [minorDigits] is 0;
     * may be `null` otherwise when the minor unit has no common English name, and the fraction
     * is then read as decimal digits.
     */
    val minorUnit: UnitName?,
) {
    init {
        require(code.length == ISO_CODE_LENGTH && code.all { it in 'A'..'Z' }) { "Not an ISO 4217 code: $code" }
        require(minorDigits in 0..MAX_MINOR_DIGITS) { "$code: minorDigits must be 0..$MAX_MINOR_DIGITS" }
        require(minorDigits > 0 || minorUnit == null) { "$code: a currency without minor digits has no minor unit" }
        val standard = Iso4217.minorDigits(code)
        require(standard == null || standard == minorDigits) {
            "$code has $standard minor digits in ISO 4217, not $minorDigits"
        }
    }

    /** Minor units in one major unit: 100 for INR, 1 for JPY, 1000 for KWD. */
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

        val INR: Currency = named("INR", "₹", "rupee", "rupees", "paisa", "paise")
        val USD: Currency = named("USD", "$", "dollar", "dollars", "cent", "cents")
        val EUR: Currency = named("EUR", "€", "euro", "euros", "cent", "cents")
        val GBP: Currency = named("GBP", "£", "pound", "pounds", "penny", "pence")
        val JPY: Currency = named("JPY", "¥", "yen", "yen")

        /** Every currency with a symbol and English names. */
        private val NAMED: Map<String, Currency> = listOf(
            INR,
            USD,
            EUR,
            GBP,
            JPY,
            named("AED", "AED", "dirham", "dirhams", "fils", "fils"),
            named("AUD", "A$", "Australian dollar", "Australian dollars", "cent", "cents"),
            named("BDT", "৳", "taka", "taka", "poisha", "poisha"),
            named("BHD", "BHD", "dinar", "dinars", "fils", "fils"),
            named("BRL", "R$", "real", "reais", "centavo", "centavos"),
            named("CAD", "CA$", "Canadian dollar", "Canadian dollars", "cent", "cents"),
            named("CHF", "CHF", "Swiss franc", "Swiss francs", "rappen", "rappen"),
            named("CNY", "CN¥", "yuan", "yuan", "fen", "fen"),
            named("DKK", "DKK", "krone", "kroner", "øre", "øre"),
            named("EGP", "E£", "Egyptian pound", "Egyptian pounds", "piastre", "piastres"),
            named("HKD", "HK$", "Hong Kong dollar", "Hong Kong dollars", "cent", "cents"),
            named("IDR", "Rp", "rupiah", "rupiah", "sen", "sen"),
            named("ILS", "₪", "shekel", "shekels", "agora", "agorot"),
            named("KES", "KSh", "Kenyan shilling", "Kenyan shillings", "cent", "cents"),
            named("KRW", "₩", "won", "won"),
            named("KWD", "KWD", "dinar", "dinars", "fils", "fils"),
            named("LKR", "LKR", "Sri Lankan rupee", "Sri Lankan rupees", "cent", "cents"),
            named("MXN", "MX$", "Mexican peso", "Mexican pesos", "centavo", "centavos"),
            named("MYR", "RM", "ringgit", "ringgit", "sen", "sen"),
            named("NGN", "₦", "naira", "naira", "kobo", "kobo"),
            named("NOK", "NOK", "krone", "kroner", "øre", "øre"),
            named("NPR", "NPR", "Nepalese rupee", "Nepalese rupees", "paisa", "paisa"),
            named("NZD", "NZ$", "New Zealand dollar", "New Zealand dollars", "cent", "cents"),
            named("OMR", "OMR", "rial", "rials", "baisa", "baisa"),
            named("PHP", "₱", "peso", "pesos", "centavo", "centavos"),
            named("PKR", "PKR", "Pakistani rupee", "Pakistani rupees", "paisa", "paisa"),
            named("PLN", "zł", "złoty", "złoty", "grosz", "groszy"),
            named("QAR", "QAR", "riyal", "riyals", "dirham", "dirhams"),
            named("SAR", "SAR", "riyal", "riyals", "halala", "halalas"),
            named("SEK", "SEK", "krona", "kronor", "öre", "öre"),
            named("SGD", "S$", "Singapore dollar", "Singapore dollars", "cent", "cents"),
            named("THB", "฿", "baht", "baht", "satang", "satang"),
            named("TRY", "₺", "lira", "lira", "kuruş", "kuruş"),
            named("VND", "₫", "dong", "dong"),
            named("ZAR", "R", "rand", "rand", "cent", "cents"),
        ).associateBy { it.code }

        /**
         * The currency with ISO 4217 [code] (upper case), or `null` when the code isn't an active
         * ISO 4217 currency. Never guesses: "Rs" or "inr" are not codes.
         */
        fun forCode(code: String): Currency? = NAMED[code] ?: Iso4217.minorDigits(code)?.let { digits ->
            Currency(code, symbol = code, digits, majorUnit = UnitName(code, code), minorUnit = null)
        }

        /** Like [forCode], but fails loudly for a code that isn't an active ISO 4217 currency. */
        fun of(code: String): Currency =
            forCode(code) ?: throw IllegalArgumentException("Not an ISO 4217 currency: $code")

        @Suppress("LongParameterList") // One currency's display data, named at every call site.
        private fun named(
            code: String,
            symbol: String,
            singular: String,
            plural: String,
            minorSingular: String? = null,
            minorPlural: String? = null,
        ): Currency = Currency(
            code = code,
            symbol = symbol,
            minorDigits = Iso4217.minorDigits(code) ?: error("$code isn't in the ISO 4217 table"),
            majorUnit = UnitName(singular, plural),
            minorUnit = minorSingular?.let { UnitName(it, minorPlural ?: it) },
        )
    }
}

/**
 * Active ISO 4217 currency codes and their minor units (the standard's "E" column), as of the
 * 2025 amendments. Funds codes (BOV, CHE, CLF…) are included; precious metals, SDRs and the
 * testing and "no currency" codes (XAU, XDR, XTS, XXX…) are not, because no ledger holds them.
 */
internal object Iso4217 {

    private val ZERO_DIGITS = setOf(
        "BIF", "CLP", "DJF", "GNF", "ISK", "JPY", "KMF", "KRW", "PYG", "RWF", "UGX", "UYI", "VND", "VUV",
        "XAF", "XOF", "XPF",
    )
    private val THREE_DIGITS = setOf("BHD", "IQD", "JOD", "KWD", "LYD", "OMR", "TND")
    private val FOUR_DIGITS = setOf("CLF", "UYW")

    private val TWO_DIGITS = (
        "AED AFN ALL AMD ANG AOA ARS AUD AWG AZN BAM BBD BDT BGN BMD BND BOB BOV BRL BSD BTN BWP BYN " +
            "BZD CAD CDF CHE CHF CHW CNY COP COU CRC CUP CVE CZK DKK DOP DZD EGP ERN ETB EUR FJD FKP GBP " +
            "GEL GHS GIP GMD GTQ GYD HKD HNL HTG HUF IDR ILS INR IRR JMD KES KGS KHR KPW KYD KZT LAK LBP " +
            "LKR LRD LSL MAD MDL MGA MKD MMK MNT MOP MRU MUR MVR MWK MXN MXV MYR MZN NAD NGN NIO NOK NPR " +
            "NZD PAB PEN PGK PHP PKR PLN QAR RON RSD RUB SAR SBD SCR SDG SEK SGD SHP SLE SOS SRD SSP STN " +
            "SVC SYP SZL THB TJS TMT TOP TRY TTD TWD TZS UAH USD USN UYU UZS VED VES WST XCD XCG YER ZAR " +
            "ZMW ZWG"
        ).split(' ').toSet()

    /** Minor digits of [code], or `null` when it isn't an active ISO 4217 currency code. */
    @Suppress("MagicNumber") // The digit counts are the table's own column.
    fun minorDigits(code: String): Int? = when (code) {
        in ZERO_DIGITS -> 0
        in TWO_DIGITS -> 2
        in THREE_DIGITS -> 3
        in FOUR_DIGITS -> 4
        else -> null
    }

    /** Every code in the table. */
    val codes: Set<String> get() = ZERO_DIGITS + TWO_DIGITS + THREE_DIGITS + FOUR_DIGITS
}
