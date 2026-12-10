package com.manikant.valo.domain.ingest.text

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyParser

/** One amount-looking number in a message, as printed and as [Money]. */
data class AmountToken(val printed: String, val money: Money, val range: IntRange)

/**
 * Finds the numbers in a message that could be amounts, read with [MoneyParser] (integer
 * arithmetic only). Digits glued to letters (`XX8744`, `PK2650588083`) are part of an account
 * mask or a reference, not an amount, unless the letters are a currency marker (`Rs500`, `INR500`).
 */
object AmountText {

    /** Indian grouping, international grouping or plain digits, with up to two decimals. */
    private val NUMBER = Regex(
        """(?<![\d,])(?<!\d\.)(\d{1,2}(?:,\d{2})*,\d{3}|\d{1,3}(?:,\d{3})+|\d+)(?:\.\d{1,2})?(?!\d)""",
    )
    private val CURRENCY_BEFORE = Regex("""(?:rs|inr|rs\.)$""", RegexOption.IGNORE_CASE)

    fun tokens(text: String, currency: Currency = Currency.INR): List<AmountToken> =
        NUMBER.findAll(text).mapNotNull { match ->
            if (!standsAlone(text, match.range.first)) return@mapNotNull null
            MoneyParser.parse(match.value, currency)?.let { AmountToken(match.value, it, match.range) }
        }.toList()

    /** Whether [amount] is printed in [text] as a number of its own. */
    fun contains(text: String, amount: Money): Boolean = tokens(text, amount.currency).any { it.money == amount }

    /** `null` unless [printed] is one amount and nothing else (a template's captured group). */
    fun parse(printed: String, currency: Currency = Currency.INR): Money? =
        MoneyParser.parse(printed.trim(), currency)?.takeUnless { it.isNegative }

    private fun standsAlone(text: String, start: Int): Boolean {
        val before = text.getOrNull(start - 1)
        return before == null || !before.isLetter() ||
            CURRENCY_BEFORE.containsMatchIn(text.substring(maxOf(0, start - CURRENCY_LOOKBACK), start))
    }

    private const val CURRENCY_LOOKBACK = 4
}
