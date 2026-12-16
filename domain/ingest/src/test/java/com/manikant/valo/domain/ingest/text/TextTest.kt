package com.manikant.valo.domain.ingest.text

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.domain.ingest.INDIA
import com.manikant.valo.domain.ingest.TestMessages.DAY
import com.manikant.valo.domain.ingest.TestMessages.inr
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmountTextTest {

    @Test
    fun `finds amounts in both groupings, with currency markers glued on`() {
        val text = "Rs.13,437.49 credited. Avl Lmt Rs.1,42,632.00. INR500 and ₹2,031.34 and 123,456.78"
        assertEquals(
            listOf(inr(13437, 49), inr(142632), inr(500), inr(2031, 34), inr(123456, 78)),
            AmountText.tokens(text, Currency.INR, INDIA.gluedAmountMarkers).map { it.money },
        )
    }

    @Test
    fun `account masks and references are not amounts`() {
        val tokens = AmountText.tokens(
            "A/c XX8744 Txn ID PK2650588083 Rs 99",
            Currency.INR,
            INDIA.gluedAmountMarkers,
        ).map {
            it.money
        }
        assertEquals(listOf(inr(99)), tokens)
        assertFalse(AmountText.contains("A/c XX8744", inr(8744), INDIA.gluedAmountMarkers))
    }

    @Test
    fun `parse reads one amount or nothing`() {
        assertEquals(inr(1700), AmountText.parse("1,700.00"))
        assertNull(AmountText.parse("1,5"))
        assertNull(AmountText.parse("12.345"))
        assertNull(AmountText.parse("-5"))
    }
}

class DateTextTest {

    @Test
    fun `reads every date style the formats use`() {
        val expected = LocalDate(2026, 3, 5)
        listOf(
            "05-03-26", "05/03/2026", "05/03/26", "05-03-2026", "05Mar26", "05-Mar-26", "05-MAR-26",
            "05 Mar 2026", "5 Mar", "Mar 05, 2026", "2026-03-05", "05/MAR/2026", "05/Mar/26",
        ).forEach { assertEquals(it, expected, DateText.parse(it, DAY)) }
    }

    @Test
    fun `a date without a year never lands more than a day after the message`() {
        assertEquals(LocalDate(2026, 3, 21), DateText.parse("21 Mar", DAY))
        assertEquals(LocalDate(2025, 12, 30), DateText.parse("30 Dec", DAY))
    }

    @Test
    fun `phone numbers, times and impossible dates are not dates`() {
        assertTrue(DateText.spans("Call 1800-555-0101 at 10:04", DAY).isEmpty())
        assertNull(DateText.parse("31-02-26", DAY))
        assertNull(DateText.parse("on 05-03-26", DAY))
    }

    @Test
    fun `finds a date inside a card alert's timestamp`() {
        val spans = DateText.spans("spent at TRENDORA*PUN on 2026-02-04:21:12:01. Avl Lmt", DAY)
        assertEquals(listOf(LocalDate(2026, 2, 4)), spans.map { it.date })
    }

    @Test
    fun `finds a slashed month-name date glued to the words after it`() {
        val spans = DateText.spans("credited to your card ending 4417 On 05/MAR/2026_value Date 05/MAR/2026", DAY)
        assertEquals(listOf(LocalDate(2026, 3, 5), LocalDate(2026, 3, 5)), spans.map { it.date })
    }
}

class SendersTest {

    @Test
    fun `header codes, phone numbers and app keys`() {
        assertEquals("ZENBNK", INDIA.senderCode("CP-ZENBNK-T"))
        assertEquals("ZENBNK", Senders.key("AD-ZENBNK", INDIA))
        assertEquals("paykite", Senders.key("PayKite", INDIA))
        assertTrue(Senders.isPhoneNumber("+915546407684"))
        assertNull(INDIA.senderCode("+915546407684"))
        // With no pack, a sender is its own key.
        assertEquals("ad-zenbnk", Senders.key("AD-ZENBNK", ActiveRegions.NONE))
    }
}
