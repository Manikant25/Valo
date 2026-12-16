package com.manikant.valo.core.common.money

import com.manikant.valo.core.common.money.Currency.Companion.INR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
    fun isoCurrenciesHaveTheStandardsMinorUnits() {
        mapOf(
            "JPY" to 0, "KRW" to 0, "VND" to 0, "CLP" to 0, "INR" to 2, "USD" to 2, "EUR" to 2, "GBP" to 2,
            "CHF" to 2, "KWD" to 3, "BHD" to 3, "OMR" to 3, "JOD" to 3, "TND" to 3, "CLF" to 4,
        )
            .forEach { (code, digits) -> assertEquals(code, digits, Currency.of(code).minorDigits) }
        assertEquals(1L, Currency.of("JPY").minorPerMajor)
        assertEquals(1_000L, Currency.of("KWD").minorPerMajor)
        val kwd = Currency.of("KWD")
        assertEquals(Money(1_500, kwd), Money.ofMajor(1, kwd) + Money(500, kwd))
    }

    @Test
    fun unknownCodesAreNotGuessed() {
        listOf("inr", "Rs", "RS", "XXX", "XAU", "ABC", "").forEach { assertNull(it, Currency.forCode(it)) }
        assertThrows(IllegalArgumentException::class.java) { Currency.of("Rs") }
    }

    @Test
    fun everyIsoCodeResolves() {
        Iso4217.codes.forEach { code ->
            val currency = Currency.of(code)
            assertEquals(code, currency.code)
            assertEquals(code, Iso4217.minorDigits(code), currency.minorDigits)
        }
        assertSame(INR, Currency.of("INR"))
    }

    @Test
    fun aCurrencyWithoutAMinorUnitNameIsReadAsDigits() {
        val francs = Money(1_205, Currency.of("XOF"))
        assertEquals("one thousand two hundred five XOF", AmountWords.spoken(francs, NumberingStyle.International))
        val lari = Money(1_205, Currency.of("GEL"))
        assertEquals("twelve GEL point zero five", AmountWords.spoken(lari, NumberingStyle.International))
    }

    @Test
    fun mixingCurrenciesThrowsATypedError() {
        val error = assertThrows(CurrencyMismatchException::class.java) {
            Money.ofMajor(1, Currency.USD) + Money.ofMajor(1, Currency.EUR)
        }
        assertEquals(Currency.USD, error.expected)
        assertEquals(Currency.EUR, error.actual)
    }

    @Test
    fun overflowThrowsInsteadOfWrapping() {
        val max = Money(Long.MAX_VALUE, INR)
        listOf<() -> Unit>(
            { max + Money(1, INR) },
            { Money(Long.MIN_VALUE, INR) - Money(1, INR) },
            { -Money(Long.MIN_VALUE, INR) },
            { max * 2 },
            { Money.ofMajor(Long.MAX_VALUE / 10, INR) },
        ).forEach { operation -> assertThrows(ArithmeticException::class.java) { operation() } }
        assertEquals(Money(Long.MIN_VALUE + 1, INR), -max)
    }

    @Test
    fun invalidCurrenciesAreRejected() {
        val unit = Currency.UnitName("unit", "units")
        listOf<() -> Unit>(
            { Currency("inr", "₹", 2, unit, unit) },
            { Currency("INR", "₹", 5, unit, unit) },
            { Currency("INR", "₹", 0, unit, null) },
            { Currency("JPY", "¥", 0, unit, unit) },
            { Currency("JPY", "¥", 2, unit, unit) },
            { Currency("KWD", "KD", 2, unit, unit) },
            { Currency("ABC", "¤", 0, unit, unit) },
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
