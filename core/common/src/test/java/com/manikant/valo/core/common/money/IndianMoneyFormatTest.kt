package com.manikant.valo.core.common.money

import com.manikant.valo.core.common.money.Currency.Companion.INR
import com.manikant.valo.core.common.money.IndianMoneyFormat.format
import org.junit.Assert.assertEquals
import org.junit.Test

/** Worked examples from APP_SPEC §10.8. The properties live in [MoneyPropertyTest]. */
class IndianMoneyFormatTest {

    private fun rupees(rupees: Long) = Money.ofMajor(rupees, INR)

    @Test
    fun groupsDigitsTheIndianWay() {
        assertEquals("₹0", format(Money.zero(INR)))
        assertEquals("₹450", format(rupees(450)))
        assertEquals("₹1,480", format(rupees(1_480)))
        assertEquals("₹46,800", format(rupees(46_800)))
        assertEquals("₹1,50,000", format(rupees(150_000)))
        assertEquals("₹2,30,00,000", format(rupees(23_000_000)))
        assertEquals("₹12,34,56,78,901", format(rupees(12_345_678_901)))
    }

    @Test
    fun showsPaiseOnlyWhenNonZero() {
        assertEquals("₹1,480.50", format(Money(148_050, INR)))
        assertEquals("₹1,480.05", format(Money(148_005, INR)))
        assertEquals("₹0.01", format(Money(1, INR)))
        assertEquals("₹1,480", format(Money(148_000, INR)))
    }

    @Test
    fun signFollowsTheKind() {
        assertEquals("−₹450", format(rupees(450), AmountKind.Debit))
        assertEquals("+₹2,000", format(rupees(2_000), AmountKind.Credit))
        assertEquals("↔ ₹10,000", format(rupees(10_000), AmountKind.Transfer))
        assertEquals("−₹1,200", format(rupees(-1_200), AmountKind.Neutral))
        // The kind decides the direction, whatever the stored sign.
        assertEquals("−₹450", format(rupees(-450), AmountKind.Debit))
        assertEquals("+₹2,000", format(rupees(-2_000), AmountKind.Credit))
    }

    @Test
    fun zeroHasNoSign() {
        assertEquals("₹0", format(Money.zero(INR), AmountKind.Debit))
        assertEquals("₹0", format(Money.zero(INR), AmountKind.Credit))
    }

    @Test
    fun compactUsesLakhAndCrore() {
        assertEquals("₹1.5L", format(rupees(150_000), compact = true))
        assertEquals("₹1L", format(rupees(100_000), compact = true))
        assertEquals("₹2.3Cr", format(rupees(23_000_000), compact = true))
        assertEquals("₹1,234.5Cr", format(rupees(12_345_000_000), compact = true))
        assertEquals("−₹4.2L", format(rupees(420_000), AmountKind.Debit, compact = true))
    }

    @Test
    fun compactRoundsHalfUpAndCarriesIntoCrore() {
        assertEquals("₹1.2L", format(rupees(124_999), compact = true))
        assertEquals("₹1.3L", format(rupees(125_000), compact = true))
        assertEquals("₹99.9L", format(rupees(9_994_999), compact = true))
        assertEquals("₹1Cr", format(rupees(9_995_000), compact = true))
    }

    @Test
    fun compactBelowALakhKeepsEveryPaisa() {
        assertEquals("₹99,999.99", format(Money(9_999_999, INR), compact = true))
        assertEquals("₹450.50", format(Money(45_050, INR), compact = true))
    }

    @Test
    fun handlesTheWholeLongRange() {
        assertEquals("₹92,23,37,20,36,85,47,758.07", format(Money(Long.MAX_VALUE, INR)))
        assertEquals("−₹92,23,37,20,36,85,47,758.08", format(Money(Long.MIN_VALUE, INR)))
    }
}
