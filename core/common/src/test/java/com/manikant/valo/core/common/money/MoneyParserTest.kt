package com.manikant.valo.core.common.money

import com.manikant.valo.core.common.money.Currency.Companion.INR
import io.kotest.property.Arb
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.of
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyParserTest {

    private fun inr(text: String) = MoneyParser.parse(text, INR)

    private fun paise(minor: Long) = Money(minor, INR)

    @Test
    fun `reads Indian and international grouping`() {
        assertEquals(paise(12_345_678), inr("1,23,456.78"))
        assertEquals(paise(12_345_678), inr("123,456.78"))
        assertEquals(paise(12_345_678), inr("123456.78"))
        assertEquals(paise(1_00_00_000_00), inr("1,00,00,000"))
        assertEquals(paise(450_00), inr("450"))
    }

    @Test
    fun `pads and checks the minor digits`() {
        assertEquals(paise(1_234_50), inr("1,234.5"))
        assertEquals(paise(1_234_50), inr("1234.500"))
        assertNull(inr("1234.505"))
        assertNull(inr("1234."))
    }

    @Test
    fun `rejects commas that fit neither grouping`() {
        assertNull(inr("1,5"))
        assertNull(inr("12,34"))
        assertNull(inr("1,23,45"))
        assertNull(inr("1,,234"))
        assertNull(inr(",234"))
        assertNull(inr("1234,567"))
    }

    @Test
    fun `strips currency markers before or after`() {
        assertEquals(paise(1_200_00), inr("₹1,200"))
        assertEquals(paise(1_200_00), inr("₹ 1,200.00"))
        assertEquals(paise(1_200_00), inr("Rs.1,200"))
        assertEquals(paise(1_200_00), inr("Rs 1,200/-"))
        assertEquals(paise(1_200_00), inr("INR 1200"))
        assertEquals(paise(1_200_00), inr("1200 INR"))
        assertEquals(paise(1_200_00), inr("rs. 1200"))
    }

    @Test
    fun `reads signs and accounting parentheses`() {
        assertEquals(paise(-1_200_00), inr("-1,200.00"))
        assertEquals(paise(-1_200_00), inr("−₹1,200"))
        assertEquals(paise(-1_200_00), inr("₹-1,200"))
        assertEquals(paise(-1_200_00), inr("(1,200.00)"))
        assertEquals(paise(1_200_00), inr("+1200"))
        assertNull(inr("(-1200)"))
        assertNull(inr("+-1200"))
    }

    @Test
    fun `rejects anything that isn't an amount`() {
        listOf("", " ", "-", "₹", "abc", "12a", "1 200", "1.2.3", ".50", "1e5", "NaN", "12 Dr").forEach {
            assertNull("\"$it\"", inr(it))
        }
    }

    @Test
    fun `covers the whole Long range and rejects overflow`() {
        assertEquals(paise(Long.MAX_VALUE), inr("92233720368547758.07"))
        assertEquals(paise(Long.MIN_VALUE), inr("-92233720368547758.08"))
        assertNull(inr("92233720368547758.08"))
        assertNull(inr("99999999999999999999999"))
    }

    @Test
    fun `uses the currency's own minor digits`() {
        assertEquals(Money(1_500, TestCurrencies.JPY), MoneyParser.parse("¥1,500", TestCurrencies.JPY))
        assertNull(MoneyParser.parse("¥1,500.5", TestCurrencies.JPY))
        assertEquals(Money(1_500, TestCurrencies.JPY), MoneyParser.parse("1,500.00", TestCurrencies.JPY))
    }

    @Test
    fun `reads back everything the formatter writes`() {
        val amounts = Arb.bind(Arb.long(), Arb.of(INR, TestCurrencies.USD, TestCurrencies.JPY)) { minor, currency ->
            Money(minor, currency)
        }
        runBlocking {
            checkAll(ITERATIONS, amounts, Arb.enum<NumberingStyle>()) { amount, style ->
                assertEquals(amount, MoneyParser.parse(MoneyFormat.format(amount, style), amount.currency))
            }
        }
    }

    private companion object {
        const val ITERATIONS = 2_000
    }
}
