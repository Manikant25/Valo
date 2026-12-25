package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import org.junit.Assert.assertEquals
import org.junit.Test

class ForeignAmountTextTest {

    @Test
    fun `an amount is read with its code before or after it, with or without a space`() {
        assertEquals(
            listOf(Money(1_499, Currency.USD)),
            ForeignAmountText.printed("PIXELFORGE SAN FRANCISCO USD 14.99"),
        )
        assertEquals(listOf(Money(1_250, Currency.EUR)), ForeignAmountText.printed("HARBOR CAFE LISBON 12.50 EUR"))
        assertEquals(listOf(Money(1_250, Currency.EUR)), ForeignAmountText.printed("HARBOR CAFE EUR12.50"))
        assertEquals(listOf(Money(123_400, Currency.USD)), ForeignAmountText.printed("HOTEL USD 1,234.00"))
        assertEquals(listOf(Money(1_500, Currency.JPY)), ForeignAmountText.printed("KONBINI TOKYO JPY 1500"))
    }

    @Test
    fun `a word that isn't a currency, or too many decimals, is no amount`() {
        assertEquals(emptyList<Money>(), ForeignAmountText.printed("POS 4417 REF 889912"))
        assertEquals(emptyList<Money>(), ForeignAmountText.printed("KONBINI JPY 15.00"))
        assertEquals(emptyList<Money>(), ForeignAmountText.printed("SHOP USDT 14.99"))
    }
}
