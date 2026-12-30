package com.manikant.valo.capture.quickadd

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up receipts: fictional shops, made-up amounts, rows as the OCR returns them. */
class ReceiptParserTest {

    private val today = LocalDate(2026, 12, 30)
    private val india = ReceiptParser(Currency.INR)

    private fun inr(major: Long, paise: Long = 0) = Money(major * 100 + paise, Currency.INR)

    @Test
    fun `a grocery receipt gives shop, grand total and date`() {
        val reading = india.parse(
            listOf(
                "KESTREL MART",
                "12 Lotus Road, Pune",
                "GSTIN 27ABCDE1234F1Z5",
                "TAX INVOICE",
                "Date: 28/12/2026 18:42",
                "Bread 1 x 45.00 45.00",
                "Milk 2 x 30.00 60.00",
                "Sub Total 105.00",
                "CGST 2.5% 2.63",
                "SGST 2.5% 2.63",
                "Round off 0.26",
                "Grand Total ₹110.52",
                "Thank you, visit again",
            ),
            today,
        )
        assertEquals("KESTREL MART", reading.merchant)
        assertEquals(inr(110, 52), reading.total)
        assertEquals(LocalDate(2026, 12, 28), reading.date)
        assertTrue(reading.totalLabelled)
    }

    @Test
    fun `the amount can sit on the row after its label`() {
        val reading = india.parse(listOf("Zenora Cafe", "TOTAL", "₹ 340.00", "CASH 500.00", "CHANGE 160.00"), today)
        assertEquals(inr(340), reading.total)
    }

    @Test
    fun `subtotals, tax totals and savings are never the total`() {
        val reading = india.parse(
            listOf("Zenora Cafe", "Subtotal 400.00", "Total Tax 20.00", "You saved 50.00", "Total 420.00"),
            today,
        )
        assertEquals(inr(420), reading.total)
    }

    @Test
    fun `amount due beats a plain total`() {
        val reading = india.parse(listOf("Kestrel Mart", "Total 500.00", "Discount 50.00", "Amount Due 450.00"), today)
        assertEquals(inr(450), reading.total)
    }

    @Test
    fun `with no total row the largest amount is a guess`() {
        val reading = india.parse(listOf("Corner Stall", "Tea 20.00", "Samosa 30.00", "Ph 98765 43210"), today)
        assertEquals(inr(30), reading.total)
        assertFalse(reading.totalLabelled)
    }

    @Test
    fun `a printed currency wins over the home currency`() {
        val reading = india.parse(listOf("Harbour Books", "TOTAL USD 23.40", "Visa ****"), today)
        assertEquals(Money(2340, Currency.USD), reading.total)
    }

    @Test
    fun `decimal commas and euro amounts read`() {
        val reading = ReceiptParser(Currency.EUR).parse(
            listOf("Bäckerei Sonne", "Brot 3,20", "Summe", "Gesamt 12,50 EUR", "Total 12,50 €", "29.12.2026"),
            today,
        )
        assertEquals(Money(1250, Currency.EUR), reading.total)
        assertEquals(LocalDate(2026, 12, 29), reading.date)
    }

    @Test
    fun `a quantity next to a price isn't read as thousands`() {
        assertEquals(inr(450), india.parse(listOf("Kestrel Mart", "Qty 1 450.00", "Total 450.00"), today).total)
        assertEquals(inr(450), india.parse(listOf("Kestrel Mart", "Rice 1 450.00"), today).total)
    }

    @Test
    fun `thousands separators read`() {
        assertEquals(inr(12450), india.parse(listOf("Kestrel Electronics", "Grand Total 12,450.00"), today).total)
    }

    @Test
    fun `dates in other shapes read, day first unless dollars`() {
        assertEquals(LocalDate(2026, 12, 5), india.parse(listOf("Shop A", "05-12-26", "Total 10.00"), today).date)
        assertEquals(LocalDate(2026, 12, 5), india.parse(listOf("Shop A", "2026-12-05", "Total 10.00"), today).date)
        assertEquals(LocalDate(2026, 12, 24), india.parse(listOf("Shop A", "24 Dec 2026", "Total 10.00"), today).date)
        assertEquals(LocalDate(2026, 12, 24), india.parse(listOf("Shop A", "Dec 24, 2026", "Total 10.00"), today).date)
        val us = ReceiptParser(Currency.USD).parse(listOf("Shop B", "12/05/2026", "Total $10.00"), today)
        assertEquals(LocalDate(2026, 12, 5), us.date)
    }

    @Test
    fun `a photo that reads spaces around the date's separators still gives the date`() {
        assertEquals(
            LocalDate(2026, 12, 28),
            india.parse(listOf("Shop A", "Date: 28 / 12 / 2026", "Total 10.00"), today).date,
        )
        assertEquals(
            LocalDate(2026, 12, 28),
            india.parse(listOf("Shop A", "2026 - 12 - 28", "Total 10.00"), today).date,
        )
    }

    @Test
    fun `a date only month-first can be, reads month-first`() {
        assertEquals(LocalDate(2026, 12, 25), india.parse(listOf("Shop A", "12/25/2026", "Total 10.00"), today).date)
    }

    @Test
    fun `future dates and very old dates are ignored`() {
        val reading = india.parse(listOf("Shop A", "Valid till 31/01/2027", "Since 01/01/2001", "Total 10.00"), today)
        assertNull(reading.date)
    }

    @Test
    fun `the shop name skips headings, addresses and phone numbers`() {
        val reading = india.parse(
            listOf("TAX INVOICE", "Tel: 020 1234 5678", "** Lotus Bakery **", "MG Road", "Total 80.00"),
            today,
        )
        assertEquals("Lotus Bakery", reading.merchant)
    }

    @Test
    fun `receipts look like receipts`() {
        assertTrue(india.parse(listOf("Kestrel Mart", "Grand Total 236.25"), today).looksLikeReceipt)
        assertTrue(india.parse(listOf("Corner Stall", "Tea 20.00", "Samosa 30.00"), today).looksLikeReceipt)
        assertTrue(india.parse(listOf("Price ₹499.00"), today).looksLikeReceipt)
        assertTrue(india.parse(listOf("28/12/2026", "Paid 120.00"), today).looksLikeReceipt)
    }

    @Test
    fun `signs, pages of text and lone numbers don't`() {
        assertFalse(india.parse(listOf("WELCOME TO", "KESTREL PARK", "Open 9 to 6"), today).looksLikeReceipt)
        assertFalse(india.parse(listOf("Chapter 3", "It was a quiet morning in the valley."), today).looksLikeReceipt)
        assertFalse(india.parse(listOf("Platform 4", "Train 12.30"), today).looksLikeReceipt)
        assertFalse(india.parse(emptyList(), today).looksLikeReceipt)
    }

    @Test
    fun `a receipt with nothing useful gives nothing`() {
        val reading = india.parse(listOf("Thank you", "Visit again"), today)
        assertNull(reading.total)
        assertNull(reading.date)
        assertNull(reading.merchant)
    }
}
