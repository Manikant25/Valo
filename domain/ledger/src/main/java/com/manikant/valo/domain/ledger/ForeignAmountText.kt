package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money

/**
 * Amounts in a named currency printed in a statement narration: a card statement bills a spend
 * abroad in the card's currency and often prints what was spent beside the payee
 * (`PIXELFORGE SAN FRANCISCO USD 14.99`, `14.99 USD`, `EUR12.50`). Only an ISO 4217 code this app
 * knows counts, and an amount with more decimals than its currency has is no amount.
 */
internal object ForeignAmountText {

    private const val NUMBER = """\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:\.\d+)?"""
    private val CODE_FIRST = Regex("""(?<![A-Za-z])([A-Z]{3})\s?($NUMBER)(?![\d.,]*\d)""")
    private val CODE_AFTER = Regex("""(?<![\d.,])($NUMBER)\s?([A-Z]{3})(?![A-Za-z])""")

    fun printed(narration: String): List<Money> {
        val codeFirst = CODE_FIRST.findAll(narration).mapNotNull { money(it.groupValues[1], it.groupValues[2]) }
        val codeAfter = CODE_AFTER.findAll(narration).mapNotNull { money(it.groupValues[2], it.groupValues[1]) }
        return (codeFirst + codeAfter).distinct().toList()
    }

    private fun money(code: String, number: String): Money? {
        val currency = Currency.forCode(code)
        val (whole, fraction) = number.replace(",", "").split('.').let { it[0] to it.getOrElse(1) { "" } }
        val units = whole.toLongOrNull()
        return if (currency == null || units == null || fraction.length > currency.minorDigits) {
            null
        } else {
            val cents = fraction.padEnd(currency.minorDigits, '0').ifEmpty { "0" }.toLong()
            val minor = units * currency.minorPerMajor + cents
            Money(minor, currency).takeIf { minor > 0 }
        }
    }
}
