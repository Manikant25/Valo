package com.manikant.valo.core.common.money

import com.manikant.valo.core.common.money.Currency.Companion.INR
import com.manikant.valo.core.common.money.NumberingStyle.Indian
import com.manikant.valo.core.common.money.NumberingStyle.International
import org.junit.Assert.assertEquals
import org.junit.Test

class AmountWordsTest {

    private fun indian(amount: Money) = AmountWords.spoken(amount, Indian)

    private fun international(amount: Money) = AmountWords.spoken(amount, International)

    private fun rupees(rupees: Long) = Money.ofMajor(rupees, INR)

    @Test
    fun readsRupeesInIndianNumbering() {
        assertEquals("rupees one thousand four hundred eighty", indian(rupees(1_480)))
        assertEquals("rupees zero", indian(Money.zero(INR)))
        assertEquals("rupees seventeen", indian(rupees(17)))
        assertEquals("rupees forty five", indian(rupees(45)))
        assertEquals("rupees one lakh fifty thousand", indian(rupees(150_000)))
        assertEquals("rupees two crore thirty lakh five thousand one hundred one", indian(rupees(23_005_101)))
    }

    @Test
    fun readsRupeesInInternationalNumbering() {
        assertEquals("one thousand four hundred eighty rupees", international(rupees(1_480)))
        assertEquals("zero rupees", international(Money.zero(INR)))
        assertEquals("one rupee", international(rupees(1)))
        assertEquals("one million five hundred thousand rupees", international(rupees(1_500_000)))
        assertEquals(
            "two billion three hundred five million nine hundred ninety nine thousand one hundred one rupees",
            international(rupees(2_305_999_101)),
        )
    }

    @Test
    fun largeTopScalesNest() {
        assertEquals("rupees one hundred twenty crore", indian(rupees(1_200_000_000)))
        assertEquals("rupees one crore crore", indian(rupees(100_000_000_000_000)))
        assertEquals("two thousand billion rupees", international(rupees(2_000_000_000_000)))
    }

    @Test
    fun readsMinorUnits() {
        assertEquals("rupees one thousand four hundred eighty and fifty paise", indian(Money(148_050, INR)))
        assertEquals("one thousand four hundred eighty rupees and fifty paise", international(Money(148_050, INR)))
        assertEquals("fifty paise", indian(Money(50, INR)))
        assertEquals("one paisa", international(Money(1, INR)))
        assertEquals("one rupee and one paisa", international(Money(101, INR)))
    }

    @Test
    fun unitNamesComeFromTheCurrency() {
        assertEquals("two dollars and one cent", international(Money(201, TestCurrencies.USD)))
        assertEquals("four hundred fifty yen", international(Money(450, TestCurrencies.JPY)))
        assertEquals("yen one lakh", indian(Money(100_000, TestCurrencies.JPY)))
    }

    @Test
    fun ignoresTheSign() {
        for (style in NumberingStyle.entries) {
            assertEquals(AmountWords.spoken(rupees(450), style), AmountWords.spoken(rupees(-450), style))
        }
    }
}
