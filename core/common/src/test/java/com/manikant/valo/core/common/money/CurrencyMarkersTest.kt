package com.manikant.valo.core.common.money

import org.junit.Assert.assertEquals
import org.junit.Test

class CurrencyMarkersTest {

    /** The currency next to [number] (its first place in [text]) for a user holding [prefer]. */
    private fun read(text: String, number: String, vararg prefer: Currency): PrintedCurrency {
        val start = text.indexOf(number)
        return CurrencyMarkers.read(text, start until start + number.length, prefer.toList())
    }

    private fun known(text: String, number: String, vararg prefer: Currency): Currency? =
        (read(text, number, *prefer) as? PrintedCurrency.Known)?.currency

    @Test
    fun `symbols and codes before the amount`() {
        assertEquals(Currency.USD, known("You spent $42.10 at Corner Cafe", "42.10"))
        assertEquals(Currency.GBP, known("Card payment of £18.25 to Kestrel Books", "18.25"))
        assertEquals(Currency.EUR, known("Kartenzahlung €12.00 bei Zenora Markt", "12.00"))
        assertEquals(Currency.EUR, known("Purchase of EUR 42.50 at Harbour Deli", "42.50"))
        assertEquals(Currency.INR, known("Rs.500.00 debited from A/c XX1234", "500.00"))
        assertEquals(Currency.INR, known("RS 500 debited", "500"))
        assertEquals(Currency.INR, known("INR500 spent", "500"))
        assertEquals(Currency.INR, known("₹ 1,200 paid", "1,200"))
    }

    @Test
    fun `a sign between the marker and the digits, and markers after the amount`() {
        assertEquals(Currency.USD, known("Refund -$9.99 from Zenora", "9.99"))
        assertEquals(Currency.USD, known("Adjustment $-9.99", "9.99"))
        assertEquals(Currency.USD, known("Debited USD -9.99", "9.99"))
        assertEquals(Currency.EUR, known("Betrag 12.00 € abgebucht", "12.00"))
        assertEquals(Currency.EUR, known("Paid 42.50 EUR at Harbour Deli.", "42.50"))
        assertEquals(Currency.of("SEK"), known("Köp 250.00 SEK", "250.00"))
    }

    @Test
    fun `before wins over after`() {
        assertEquals(Currency.GBP, known("£12.00 EUR", "12.00"))
    }

    @Test
    fun `no marker, or letters that aren't one`() {
        assertEquals(PrintedCurrency.Unmarked, read("A/c XX1234 debited by 500.00 on 20-Dec", "500.00"))
        assertEquals(PrintedCurrency.Unmarked, read("Paid 500 FOR NETFLIX", "500"))
        assertEquals(PrintedCurrency.Unmarked, read("charged 42 hours 500 ago", "500"))
        assertEquals(PrintedCurrency.Unmarked, read("CONFIRM 500 now", "500"))
        assertEquals(PrintedCurrency.Unmarked, read("Paid 500 EURO", "500"))
        assertEquals(PrintedCurrency.Unmarked, read("XAUD 500", "500"))
    }

    @Test
    fun `codes that are words count only for a user holding them`() {
        assertEquals(PrintedCurrency.Unmarked, read("PAID 500 TOP UP", "500"))
        assertEquals(PrintedCurrency.Unmarked, read("PAID 500 TRY AGAIN", "500"))
        assertEquals(Currency.of("TRY"), known("PAID 500 TRY", "500", Currency.of("TRY")))
        assertEquals(Currency.of("TRY"), known("Ödeme ₺500", "500"))
    }

    @Test
    fun `an ambiguous dollar is the user's own dollar, else the US dollar`() {
        assertEquals(Currency.USD, known("You spent $42.10", "42.10", Currency.INR))
        assertEquals(Currency.of("CAD"), known("You spent $42.10", "42.10", Currency.of("CAD")))
        assertEquals(Currency.of("AUD"), known("You spent $42.10", "42.10", Currency.EUR, Currency.of("AUD")))
        // A prefixed dollar is never ambiguous.
        assertEquals(Currency.USD, known("You spent US$42.10", "42.10", Currency.of("CAD")))
        assertEquals(Currency.of("CAD"), known("You spent C$42.10", "42.10"))
        assertEquals(Currency.of("SGD"), known("Paid S$ 42.10", "42.10"))
    }

    @Test
    fun `other shared markers`() {
        assertEquals(Currency.JPY, known("¥1200 paid", "1200"))
        assertEquals(Currency.of("CNY"), known("¥1200 paid", "1200", Currency.of("CNY")))
        assertEquals(Currency.of("PKR"), known("Rs. 500 debited", "500", Currency.of("PKR")))
        assertEquals(Currency.of("NOK"), known("Kjøp 250.00 kr", "250.00", Currency.of("NOK")))
    }

    @Test
    fun `kronor without one of the user's is unresolved`() {
        val printed = read("Köp 250.00 kr", "250.00", Currency.EUR)
        assertEquals(
            PrintedCurrency.Unresolved("kr", listOf("SEK", "NOK", "DKK", "ISK").map(Currency::of)),
            printed,
        )
    }
}
