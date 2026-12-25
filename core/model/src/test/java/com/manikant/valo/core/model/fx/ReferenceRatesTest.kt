package com.manikant.valo.core.model.fx

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReferenceRatesTest {

    private val eur = Currency.EUR
    private val usd = Currency.USD
    private val inr = Currency.INR
    private val friday = LocalDate(2026, 3, 6)
    private val thursday = LocalDate(2026, 3, 5)

    /** The ECB file's shape, with made-up rates. */
    private val file = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gesmes:Envelope xmlns:gesmes="http://www.gesmes.org/xml/2002-08-01"><Cube>
        <Cube time="2026-03-06"><Cube currency="USD" rate="1.25"/><Cube currency="INR" rate="105"/>
        <Cube currency="XYZ" rate="3"/><Cube currency="JPY" rate="oops"/></Cube>
        <Cube time="2026-03-05"><Cube currency="USD" rate="1.2"/><Cube currency="INR" rate="102"/></Cube>
        </Cube></gesmes:Envelope>
    """.trimIndent()

    private val rates = ReferenceRates(ReferenceRates.parseEcb(file))

    @Test
    fun `the ECB file reads into one rate per day and known currency`() {
        val parsed = ReferenceRates.parseEcb(file)
        assertEquals(4, parsed.size)
        assertTrue(parsed.all { it.from == eur })
        assertEquals(FxRate.parse(eur, usd, friday, "1.25"), parsed.first())
        assertTrue(ReferenceRates.parseEcb("<html>Not found</html>").isEmpty())
    }

    @Test
    fun `a pair without the euro goes through it on one day, exactly`() {
        assertEquals(FxRate.of(usd, inr, friday, 84), rates.rate(usd, inr, friday))
        assertEquals(Money(105_000, inr), rates.rate(usd, inr, friday)!!.convert(Money(1_250, usd)))
        assertEquals(FxRate.of(usd, inr, thursday, 85), rates.rate(usd, inr, thursday))
        assertEquals(FxRate.parse(eur, inr, friday, "105"), rates.rate(eur, inr, friday))
        assertEquals(FxRate.parse(eur, usd, friday, "1.25").inverse(), rates.rate(usd, eur, friday))
    }

    @Test
    fun `a weekend takes the latest earlier day, up to a week, never a later one`() {
        assertEquals(FxRate.of(usd, inr, friday, 84), rates.rate(usd, inr, LocalDate(2026, 3, 8)))
        assertNull(rates.rate(usd, inr, LocalDate(2026, 3, 4)))
        assertNull(rates.rate(usd, inr, LocalDate(2026, 3, 14)))
        assertNull(rates.rate(Currency.JPY, inr, friday))
        assertEquals(friday, rates.latestDay)
        assertNull(ReferenceRates(emptyList()).rate(usd, inr, friday))
    }
}
