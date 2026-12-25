package com.manikant.valo.domain.ingest.text

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyParser

/** One amount-looking number in a message, as printed and as [Money]. */
data class AmountToken(val printed: String, val money: Money, val range: IntRange)

/**
 * Finds the numbers in a message that could be amounts, read with [MoneyParser] (integer
 * arithmetic only). Digits glued to letters (`XX8744`, `PK2650588083`) are part of an account
 * mask or a reference, not an amount, unless the letters are a currency marker an active region
 * pack knows ([com.manikant.valo.domain.regions.ClassifierRules.gluedAmountMarker]).
 */
object AmountText {

    /** Two-digit grouping, three-digit grouping or plain digits, with up to two decimals. */
    private val NUMBER = Regex(
        """(?<![\d,])(?<!\d\.)(\d{1,2}(?:,\d{2})*,\d{3}|\d{1,3}(?:,\d{3})+|\d+)(?:\.\d{1,2})?(?!\d)""",
    )

    /** [gluedMarkers]: the active packs' currency markers that may be glued to the digits. */
    fun tokens(text: String, currency: Currency, gluedMarkers: List<Regex>): List<AmountToken> =
        NUMBER.findAll(text).mapNotNull { match ->
            if (!standsAlone(text, match.range.first, gluedMarkers)) return@mapNotNull null
            MoneyParser.parse(match.value, currency)?.let { AmountToken(match.value, it, match.range) }
        }.toList()

    /** Whether [amount] is printed in [text] as a number of its own. */
    fun contains(text: String, amount: Money, gluedMarkers: List<Regex>): Boolean =
        tokens(text, amount.currency, gluedMarkers).any { it.money == amount }

    /**
     * Where [printed], one amount as copied from [text] (digits, grouping commas and a decimal
     * point), stands in [text] as a number of its own: the same value, whatever its grouping
     * (`1234.5` is printed as `1,234.50`). In text order.
     */
    fun positions(text: String, printed: String, gluedMarkers: List<Regex>): List<IntRange> {
        val wanted = canonical(printed.trim()) ?: return emptyList()
        return NUMBER.findAll(text)
            .filter { standsAlone(text, it.range.first, gluedMarkers) && canonical(it.value) == wanted }
            .map { it.range }
            .toList()
    }

    /** The first number in [printed] and where it is, for a value printed with a sign or marker. */
    fun number(printed: String): MatchResult? = NUMBER.find(printed)

    /** A number's value as text, grouping and insignificant zeros dropped: `01,234.50` → `1234.5`. */
    private fun canonical(number: String): String? {
        val match = PLAIN_NUMBER.matchEntire(number.replace(",", "")) ?: return null
        val whole = match.groupValues[1].trimStart('0').ifEmpty { "0" }
        val fraction = match.groupValues[2].trimEnd('0')
        return if (fraction.isEmpty()) whole else "$whole.$fraction"
    }

    /** Digits with an optional fraction, grouping already dropped. */
    private val PLAIN_NUMBER = Regex("""(\d+)(?:\.(\d*))?""")

    /** `null` unless [printed] is one amount and nothing else (a template's captured group). */
    fun parse(printed: String, currency: Currency = Currency.INR): Money? =
        MoneyParser.parse(printed.trim(), currency)?.takeUnless { it.isNegative }

    private fun standsAlone(text: String, start: Int, gluedMarkers: List<Regex>): Boolean {
        val before = text.getOrNull(start - 1)
        val glued = text.substring(maxOf(0, start - CURRENCY_LOOKBACK), start)
        return before == null || !before.isLetter() || gluedMarkers.any { it.containsMatchIn(glued) }
    }

    private const val CURRENCY_LOOKBACK = 4
}
