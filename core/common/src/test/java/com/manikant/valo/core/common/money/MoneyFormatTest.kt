package com.manikant.valo.core.common.money

import com.manikant.valo.core.common.money.Currency.Companion.INR
import com.manikant.valo.core.common.money.NumberingStyle.Indian
import com.manikant.valo.core.common.money.NumberingStyle.International
import org.junit.Assert.assertEquals
import org.junit.Test

/** Worked examples from APP_SPEC §10.8 in both styles. The properties live in [MoneyPropertyTest]. */
class MoneyFormatTest {

    private fun rupees(rupees: Long) = Money.ofMajor(rupees, INR)

    private fun indian(amount: Money, kind: AmountKind = AmountKind.Neutral, compact: Boolean = false) =
        MoneyFormat.format(amount, Indian, kind, compact)

    private fun international(amount: Money, kind: AmountKind = AmountKind.Neutral, compact: Boolean = false) =
        MoneyFormat.format(amount, International, kind, compact)

    @Test
    fun groupsDigitsTheIndianWay() {
        assertEquals("₹0", indian(Money.zero(INR)))
        assertEquals("₹450", indian(rupees(450)))
        assertEquals("₹1,480", indian(rupees(1_480)))
        assertEquals("₹46,800", indian(rupees(46_800)))
        assertEquals("₹1,50,000", indian(rupees(150_000)))
        assertEquals("₹2,30,00,000", indian(rupees(23_000_000)))
        assertEquals("₹12,34,56,78,901", indian(rupees(12_345_678_901)))
    }

    @Test
    fun groupsDigitsInThreesInternationally() {
        assertEquals("₹0", international(Money.zero(INR)))
        assertEquals("₹450", international(rupees(450)))
        assertEquals("₹1,480", international(rupees(1_480)))
        assertEquals("₹1,500,000", international(rupees(1_500_000)))
        assertEquals("₹12,345,678,901", international(rupees(12_345_678_901)))
    }

    @Test
    fun showsMinorUnitsOnlyWhenNonZero() {
        assertEquals("₹1,480.50", indian(Money(148_050, INR)))
        assertEquals("₹1,480.05", international(Money(148_005, INR)))
        assertEquals("₹0.01", indian(Money(1, INR)))
        assertEquals("₹1,480", international(Money(148_000, INR)))
    }

    @Test
    fun minorDigitsComeFromTheCurrency() {
        assertEquals("US\$1,234.56", international(Money(123_456, TestCurrencies.USD)))
        assertEquals("¥123,456", international(Money(123_456, TestCurrencies.JPY)))
        assertEquals("¥1.2L", indian(Money(123_456, TestCurrencies.JPY), compact = true))
    }

    @Test
    fun signFollowsTheKindInBothStyles() {
        for (style in NumberingStyle.entries) {
            assertEquals("−₹450", MoneyFormat.format(rupees(450), style, AmountKind.Debit))
            assertEquals("+₹2,000", MoneyFormat.format(rupees(2_000), style, AmountKind.Credit))
            assertEquals("↔ ₹10,000", MoneyFormat.format(rupees(10_000), style, AmountKind.Transfer))
            assertEquals("−₹1,200", MoneyFormat.format(rupees(-1_200), style, AmountKind.Neutral))
            // The kind decides the direction, whatever the stored sign.
            assertEquals("+₹2,000", MoneyFormat.format(rupees(-2_000), style, AmountKind.Credit))
            assertEquals("₹0", MoneyFormat.format(Money.zero(INR), style, AmountKind.Debit))
        }
    }

    @Test
    fun compactUsesLakhAndCrore() {
        assertEquals("₹1.5L", indian(rupees(150_000), compact = true))
        assertEquals("₹1L", indian(rupees(100_000), compact = true))
        assertEquals("₹2.3Cr", indian(rupees(23_000_000), compact = true))
        assertEquals("₹1,234.5Cr", indian(rupees(12_345_000_000), compact = true))
        assertEquals("−₹4.2L", indian(rupees(420_000), AmountKind.Debit, compact = true))
    }

    @Test
    fun compactUsesThousandMillionAndBillion() {
        assertEquals("₹1.5K", international(rupees(1_500), compact = true))
        assertEquals("₹150K", international(rupees(150_000), compact = true))
        assertEquals("₹2.3M", international(rupees(2_300_000), compact = true))
        assertEquals("₹1.2B", international(rupees(1_234_000_000), compact = true))
        assertEquals("₹12,345.7B", international(rupees(12_345_678_901_234), compact = true))
        assertEquals("+₹46.8K", international(rupees(46_800), AmountKind.Credit, compact = true))
    }

    @Test
    fun compactRoundsHalfUpAndCarriesIntoTheNextUnit() {
        assertEquals("₹1.2L", indian(rupees(124_999), compact = true))
        assertEquals("₹1.3L", indian(rupees(125_000), compact = true))
        assertEquals("₹99.9L", indian(rupees(9_994_999), compact = true))
        assertEquals("₹1Cr", indian(rupees(9_995_000), compact = true))
        assertEquals("₹999.9K", international(rupees(999_949), compact = true))
        assertEquals("₹1M", international(rupees(999_950), compact = true))
        assertEquals("₹1B", international(rupees(999_950_000), compact = true))
    }

    @Test
    fun compactBelowTheFirstUnitKeepsEveryMinorUnit() {
        assertEquals("₹99,999.99", indian(Money(9_999_999, INR), compact = true))
        assertEquals("₹999.99", international(Money(99_999, INR), compact = true))
    }

    @Test
    fun handlesTheWholeLongRange() {
        assertEquals("₹92,23,37,20,36,85,47,758.07", indian(Money(Long.MAX_VALUE, INR)))
        assertEquals("−₹92,23,37,20,36,85,47,758.08", indian(Money(Long.MIN_VALUE, INR)))
        assertEquals("₹92,233,720,368,547,758.07", international(Money(Long.MAX_VALUE, INR)))
        assertEquals("−₹92,233,720,368,547,758.08", international(Money(Long.MIN_VALUE, INR)))
    }
}
