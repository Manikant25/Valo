package com.manikant.valo.core.common.money

import com.manikant.valo.core.common.money.Currency.Companion.INR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyTest {

    @Test
    fun arithmeticStaysInMinorUnits() {
        val total = Money.ofMajor(450, INR) + Money(50, INR) - Money(25, INR)

        assertEquals(Money(45_025, INR), total)
        assertEquals(Money(-45_025, INR), -total)
        assertEquals(Money(90_050, INR), total * 2)
        assertTrue(Money(1, INR) > Money.zero(INR))
    }

    @Test
    fun mixingCurrenciesFailsWithTheirCodes() {
        val rupees = Money.ofMajor(1, INR)
        val dollars = Money.ofMajor(1, TestCurrencies.USD)

        listOf<() -> Unit>(
            { rupees + dollars },
            { rupees - dollars },
            { rupees.compareTo(dollars) },
            { listOf(rupees, dollars).sum(INR) },
            { listOf(dollars).sum(INR) },
        ).forEach { operation ->
            val error = assertThrows(IllegalArgumentException::class.java) { operation() }
            assertEquals("Can't combine INR with USD", error.message)
        }
    }

    @Test
    fun anEmptySumIsZeroInTheGivenCurrency() {
        assertEquals(Money.zero(TestCurrencies.USD), emptyList<Money>().sum(TestCurrencies.USD))
    }

    @Test
    fun minorUnitsFollowTheCurrency() {
        assertEquals(100L, INR.minorPerMajor)
        assertEquals(1L, TestCurrencies.JPY.minorPerMajor)
        assertEquals(Money(450, TestCurrencies.JPY), Money.ofMajor(450, TestCurrencies.JPY))
    }

    @Test
    fun currenciesAreEqualByCode() {
        val copy = Currency("INR", "Rs", 2, INR.majorUnit, INR.minorUnit)
        assertEquals(INR, copy)
        assertEquals(INR.hashCode(), copy.hashCode())
    }

    @Test
    fun invalidCurrenciesAreRejected() {
        val unit = Currency.UnitName("unit", "units")
        listOf<() -> Unit>(
            { Currency("inr", "₹", 2, unit, unit) },
            { Currency("INR", "₹", 5, unit, unit) },
            { Currency("INR", "₹", 2, unit, null) },
            { Currency("INR", "₹", 0, unit, unit) },
        ).forEach { create -> assertThrows(IllegalArgumentException::class.java) { create() } }
    }
}

/** Currencies Valo doesn't support yet, to prove nothing assumes INR. */
internal object TestCurrencies {
    val USD = Currency(
        code = "USD",
        symbol = "US\$",
        minorDigits = 2,
        majorUnit = Currency.UnitName("dollar", "dollars"),
        minorUnit = Currency.UnitName("cent", "cents"),
    )
    val JPY = Currency(
        code = "JPY",
        symbol = "¥",
        minorDigits = 0,
        majorUnit = Currency.UnitName("yen", "yen"),
        minorUnit = null,
    )
}
