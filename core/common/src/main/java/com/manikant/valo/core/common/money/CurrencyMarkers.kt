package com.manikant.valo.core.common.money

/** What a message prints next to an amount to say its currency. */
sealed interface PrintedCurrency {
    /** A marker that names one currency, or one the user's own currencies settled. */
    data class Known(val currency: Currency, val marker: String) : PrintedCurrency

    /** No currency marker next to the amount: the caller's own default applies. */
    data object Unmarked : PrintedCurrency

    /**
     * A marker shared by several currencies (`kr`: Swedish, Norwegian, Danish, Icelandic) when
     * none of them is the user's and none is the obvious one: guessing would store the wrong
     * money, so the reading goes to the user.
     */
    data class Unresolved(val marker: String, val candidates: List<Currency>) : PrintedCurrency
}

/**
 * Reads the currency printed next to an amount in a bank's message: a symbol (`€`, `£`, `$`), a
 * prefixed dollar (`US$`, `C$`, `A$`), a local abbreviation (`Rs.`, `kr`, `RM`) or an ISO 4217
 * code (`USD`, `EUR`). The marker sits right before the number (an optional sign and spaces in
 * between: `-$42.10`, `USD 42.10`) or right after it (`42.10 EUR`, `12,00 €`). Before wins when
 * both are there.
 *
 * Some markers name several currencies (`$`, `¥`, `£`, `Rs`, `kr`). The user's own currencies
 * settle them ([read]'s `prefer`, most trusted first: the home currency, then the regions'):
 * `$` is Canadian for a user in Canada. Otherwise a marker with one widely used currency gives
 * that one (`$` → USD, `¥` → JPY, `£` → GBP, `Rs` → INR); one without (`kr`) is
 * [PrintedCurrency.Unresolved].
 *
 * A few ISO codes are everyday English words (`ALL`, `TOP`, `TRY`…), which upper-case alerts
 * print after amounts ("500 TOP UP"); those count only when the user holds that currency.
 */
object CurrencyMarkers {

    private class Marker(
        val text: String,
        /** Every currency the marker is used for. */
        val candidates: List<Currency>,
        /** The one it means when the user holds none of [candidates]; `null` when there is no obvious one. */
        val primary: Currency?,
        val ignoreCase: Boolean = false,
    ) {
        /** Letters in the marker: it must then stand apart from neighbouring letters and digits. */
        val isWord: Boolean = text.any(Char::isLetter)
    }

    private fun one(text: String, code: String, ignoreCase: Boolean = false): Marker =
        Currency.of(code).let { Marker(text, listOf(it), it, ignoreCase) }

    private fun shared(text: String, primary: String?, vararg codes: String, ignoreCase: Boolean = false): Marker =
        Marker(text, codes.map(Currency::of), primary?.let(Currency::of), ignoreCase)

    private val DOLLARS = arrayOf("USD", "CAD", "AUD", "NZD", "SGD", "HKD", "TWD", "MXN", "ARS", "CLP", "COP")
    private val POUNDS = arrayOf("GBP", "EGP", "GIP", "FKP", "SHP")
    private val YEN = arrayOf("JPY", "CNY")
    private val RUPEES = arrayOf("INR", "PKR", "LKR", "NPR", "MUR", "SCR")
    private val KRONER = arrayOf("SEK", "NOK", "DKK", "ISK")

    /** Longest first, so `US$` is read before `$` and `Rs.` before `Rs`. */
    private val MARKERS: List<Marker> = listOf(
        one("€", "EUR"),
        one("₹", "INR"),
        one("₩", "KRW"),
        one("₦", "NGN"),
        one("₱", "PHP"),
        one("฿", "THB"),
        one("₺", "TRY"),
        one("₫", "VND"),
        one("₪", "ILS"),
        one("৳", "BDT"),
        one("₴", "UAH"),
        one("₽", "RUB"),
        one("₸", "KZT"),
        one("₾", "GEL"),
        one("₼", "AZN"),
        one("zł", "PLN"),
        one("Kč", "CZK"),
        one("US$", "USD"),
        one("CA$", "CAD"),
        one("C$", "CAD"),
        one("AU$", "AUD"),
        one("A$", "AUD"),
        one("NZ$", "NZD"),
        one("HK$", "HKD"),
        one("SG$", "SGD"),
        one("S$", "SGD"),
        one("NT$", "TWD"),
        one("R$", "BRL"),
        one("MX$", "MXN"),
        one("CN¥", "CNY"),
        one("JP¥", "JPY"),
        one("RMB", "CNY"),
        one("E£", "EGP"),
        one("Rp", "IDR"),
        one("RM", "MYR"),
        one("KSh", "KES"),
        shared("$", "USD", *DOLLARS),
        shared("£", "GBP", *POUNDS),
        shared("¥", "JPY", *YEN),
        shared("Rs.", "INR", *RUPEES, ignoreCase = true),
        shared("Rs", "INR", *RUPEES, ignoreCase = true),
        shared("₨", "INR", *RUPEES),
        shared("kr.", null, *KRONER, ignoreCase = true),
        shared("kr", null, *KRONER, ignoreCase = true),
    ).sortedByDescending { it.text.length }

    /** ISO codes that are also everyday words; read only when the user holds the currency. */
    private val WORD_CODES = setOf("ALL", "AMD", "BAM", "BOB", "CUP", "GEL", "MAD", "MOP", "PEN", "SOS", "TOP", "TRY")

    private const val CODE_LENGTH = 3
    private val SIGNS = setOf('-', '−', '+')

    /**
     * The currency printed next to the amount at [amount] (the number's range in [text]). [prefer]
     * are the user's own currencies, most trusted first.
     */
    fun read(text: String, amount: IntRange, prefer: List<Currency>): PrintedCurrency =
        before(text, amount.first, prefer) ?: after(text, amount.last + 1, prefer) ?: PrintedCurrency.Unmarked

    private fun before(text: String, start: Int, prefer: List<Currency>): PrintedCurrency? {
        var end = skipSpaces(text, start, backwards = true)
        if (end > 0 && text[end - 1] in SIGNS) end = skipSpaces(text, end - 1, backwards = true)
        val head = text.substring(0, end)
        val marker = MARKERS.firstOrNull { marker ->
            head.endsWith(marker.text, marker.ignoreCase) &&
                (!marker.isWord || !text.getOrNull(end - marker.text.length - 1).isWordChar())
        }
        return marker?.let { resolve(it, prefer) } ?: code(text, end, prefer, before = true)
    }

    private fun after(text: String, from: Int, prefer: List<Currency>): PrintedCurrency? {
        val start = skipSpaces(text, from, backwards = false)
        val tail = text.substring(start)
        val marker = MARKERS.firstOrNull { marker ->
            tail.startsWith(marker.text, marker.ignoreCase) &&
                (!marker.isWord || !text.getOrNull(start + marker.text.length).isWordChar())
        }
        return marker?.let { resolve(it, prefer) } ?: code(text, start, prefer, before = false)
    }

    /**
     * The three letters of [text] ending at [end] ([before]) or starting at [end] as an ISO code,
     * standing apart from the letters around it: in "XAUD 5" or "5 USDT" there is no code.
     */
    private fun code(text: String, end: Int, prefer: List<Currency>, before: Boolean): PrintedCurrency? {
        val start = if (before) end - CODE_LENGTH else end
        if (start < 0 || start + CODE_LENGTH > text.length) return null
        val candidate = text.substring(start, start + CODE_LENGTH)
        val outside = text.getOrNull(if (before) start - 1 else start + CODE_LENGTH)
        val currency = candidate.takeIf { c -> c.all { it in 'A'..'Z' } }?.let(Currency::forCode)
        val wordAllowed = candidate !in WORD_CODES || prefer.any { it.code == candidate }
        return if (currency != null && wordAllowed && !outside.isWordChar()) {
            PrintedCurrency.Known(currency, candidate)
        } else {
            null
        }
    }

    private fun resolve(marker: Marker, prefer: List<Currency>): PrintedCurrency {
        val chosen = prefer.firstOrNull { it in marker.candidates } ?: marker.primary
        return if (chosen != null) {
            PrintedCurrency.Known(chosen, marker.text)
        } else {
            PrintedCurrency.Unresolved(marker.text, marker.candidates)
        }
    }

    private fun skipSpaces(text: String, from: Int, backwards: Boolean): Int {
        var at = from
        if (backwards) {
            while (at > 0 && text[at - 1].isWhitespace()) at--
        } else {
            while (at < text.length && text[at].isWhitespace()) at++
        }
        return at
    }

    private fun Char?.isWordChar(): Boolean = this != null && isLetterOrDigit()
}
