package com.manikant.valo.capture.quickadd

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyParser

internal enum class TokenKind { NUMBER, WORD, CURRENCY, PUNCTUATION }

internal class Token(val text: String, val kind: TokenKind) {
    val lower: String = text.lowercase()
}

/** Splits a quick-add sentence into numbers, words, currency markers and punctuation. */
internal fun tokenize(text: String): List<Token> = TOKEN.findAll(text).map { match ->
    val value = match.value
    val kind = when {
        match.groups[CURRENCY_GROUP] != null || value.lowercase() in CURRENCY_WORDS -> TokenKind.CURRENCY
        match.groups[NUMBER_GROUP] != null -> TokenKind.NUMBER
        match.groups[WORD_GROUP] != null -> TokenKind.WORD
        else -> TokenKind.PUNCTUATION
    }
    Token(value, kind)
}.toList()

/** An amount found in the sentence, and the tokens it used (number, currency marker, `k`/`lakh`). */
internal class AmountCandidate(val amount: Money, val markedAsMoney: Boolean, val tokenIndices: Set<Int>)

/**
 * Every positive amount in [tokens]: `500`, `1,200`, `₹80`, `Rs. 2,000`, `450 rupees`, `5k`,
 * `1.5 lakh`. Integer arithmetic only: the multiplier is applied to minor units.
 */
internal fun amountCandidates(tokens: List<Token>, currency: Currency): List<AmountCandidate> =
    tokens.indices.filter { tokens[it].kind == TokenKind.NUMBER }.mapNotNull { index ->
        val base = MoneyParser.parse(tokens[index].text, currency) ?: return@mapNotNull null
        val next = tokens.getOrNull(index + 1)
        val multiplier = next?.lower?.let(MULTIPLIERS::get)
        val afterNumber = if (multiplier != null) index + 2 else index + 1
        val currencyBefore = tokens.getOrNull(index - 1)?.kind == TokenKind.CURRENCY
        val currencyAfter = tokens.getOrNull(afterNumber)?.kind == TokenKind.CURRENCY
        val amount = if (multiplier == null) base else multiplied(base, multiplier)
        amount?.takeIf { !it.isZero }?.let {
            val used = buildSet {
                add(index)
                if (multiplier != null) add(index + 1)
                if (currencyBefore) add(index - 1)
                if (currencyAfter) add(afterNumber)
            }
            AmountCandidate(it, markedAsMoney = currencyBefore || currencyAfter, tokenIndices = used)
        }
    }

private fun multiplied(amount: Money, multiplier: Int): Money? =
    amount.takeIf { it.minor <= Long.MAX_VALUE / multiplier }?.times(multiplier)

private const val CURRENCY_GROUP = 1
private const val NUMBER_GROUP = 2
private const val WORD_GROUP = 3

private val TOKEN = Regex(
    """(₹|(?i:rs\.?|inr)(?=[\s\d]|$))|(\d+(?:,\d+)*(?:\.\d+)?)|([\p{L}\p{N}@_'.-]*[\p{L}\p{N}@_'-])|([,;:.!?])""",
)

private val CURRENCY_WORDS = setOf("rs", "rs.", "inr", "rupee", "rupees", "rupaye", "rupay", "₹")

private val MULTIPLIERS = mapOf(
    "k" to 1_000,
    "thousand" to 1_000,
    "hazaar" to 1_000,
    "hazar" to 1_000,
    "lakh" to 100_000,
    "lakhs" to 100_000,
    "lac" to 100_000,
    "lacs" to 100_000,
)
