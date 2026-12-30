package com.manikant.valo.core.model.fx

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class FxTest {

    private val usd = Currency.USD
    private val inr = Currency.INR
    private val eur = Currency.EUR
    private val jpy = Currency.JPY
    private val kwd = Currency.of("KWD")
    private val day = LocalDate(2026, 12, 1)

    @Test
    fun aDecimalRateIsReadExactlyInLowestTerms() {
        val rate = FxRate.parse(usd, inr, day, "83.2150")
        assertEquals(16_643L, rate.numerator)
        assertEquals(200L, rate.denominator)
        assertEquals(FxRate.of(usd, inr, day, 832_150, 10_000), rate)
        assertEquals(FxRate.of(usd, inr, day, 1), FxRate.parse(usd, inr, day, "1.000"))
    }

    @Test
    fun badRatesAreRejected() {
        listOf("", "-1", "0", "0.000", "1e3", "83,21", "NaN", "1.2.3").forEach { text ->
            assertThrows(text, IllegalArgumentException::class.java) { FxRate.parse(usd, inr, day, text) }
        }
        assertThrows(IllegalArgumentException::class.java) { FxRate.of(usd, usd, day, 1) }
        assertThrows(IllegalArgumentException::class.java) { FxRate.of(usd, inr, day, 0) }
    }

    @Test
    fun conversionRoundsHalfToEvenInTheTargetsMinorUnit() {
        // 1 USD = 83.215 INR: $0.10 is ₹8.3215 → ₹8.32; $0.30 is ₹24.9645 → ₹24.96; $0.50 is ₹41.6075 → ₹41.61.
        val rate = FxRate.parse(usd, inr, day, "83.215")
        assertEquals(Money(832, inr), rate.convert(Money(10, usd)))
        assertEquals(Money(2_496, inr), rate.convert(Money(30, usd)))
        assertEquals(Money(4_161, inr), rate.convert(Money(50, usd)))
        // Exact halves go to the even neighbour, the same way for negative amounts.
        val half = FxRate.parse(usd, eur, day, "0.5")
        assertEquals(Money(0, eur), half.convert(Money(1, usd)))
        assertEquals(Money(2, eur), half.convert(Money(3, usd)))
        assertEquals(Money(2, eur), half.convert(Money(5, usd)))
        assertEquals(Money(4, eur), half.convert(Money(7, usd)))
        assertEquals(Money(-2, eur), half.convert(Money(-3, usd)))
        assertEquals(Money(-2, eur), half.convert(Money(-5, usd)))
    }

    @Test
    fun roundingIsSymmetricSoARefundCancelsItsPurchase() {
        val rate = FxRate.parse(eur, inr, day, "90.1234")
        (1L..2_000L).forEach { cents ->
            val spent = rate.convert(Money(cents, eur))
            val refunded = rate.convert(Money(-cents, eur))
            assertEquals(spent, -refunded)
        }
    }

    @Test
    fun minorUnitsFollowEachCurrency() {
        // ¥1,000 at 0.0067 USD per yen = $6.70; zero-digit and three-digit currencies scale right.
        assertEquals(Money(670, usd), FxRate.parse(jpy, usd, day, "0.0067").convert(Money(1_000, jpy)))
        // $1 = ¥149.5: 3 cents is ¥4.485 → ¥4.
        assertEquals(Money(4, jpy), FxRate.parse(usd, jpy, day, "149.5").convert(Money(3, usd)))
        // 1 KWD = 270.123 INR: 1.500 KWD (1,500 fils) = ₹405.1845 → ₹405.18.
        assertEquals(Money(40_518, inr), FxRate.parse(kwd, inr, day, "270.123").convert(Money(1_500, kwd)))
        // ₹1,000 at 0.003702 KWD per rupee = 3.702 KWD.
        assertEquals(Money(3_702, kwd), FxRate.parse(inr, kwd, day, "0.003702").convert(Money(100_000, inr)))
    }

    @Test
    fun theInverseIsExact() {
        val rate = FxRate.parse(usd, inr, day, "80")
        assertEquals(Money(100, usd), rate.inverse().convert(Money(8_000, inr)))
        assertEquals(rate, rate.inverse().inverse())
    }

    @Test
    fun largeAmountsConvertWithoutOverflowOrFailLoudly() {
        val rate = FxRate.parse(usd, inr, day, "83.2150")
        val tenBillionDollars = Money.ofMajor(10_000_000_000, usd)
        assertEquals(Money.ofMajor(832_150_000_000, inr), rate.convert(tenBillionDollars))
        val huge = Money(Long.MAX_VALUE / 2, usd)
        assertThrows(ArithmeticException::class.java) { rate.convert(huge) }
    }

    @Test
    fun aRateConvertsOnlyItsOwnCurrency() {
        assertThrows(IllegalArgumentException::class.java) {
            FxRate.parse(usd, inr, day, "83").convert(Money(1, eur))
        }
    }

    @Test
    fun theTableUsesTheDaysRateOrTheLatestEarlierOneWithinAWeek() {
        val monday = LocalDate(2026, 11, 30)
        val friday = LocalDate(2026, 11, 27)
        val table = FxRateTable(
            listOf(FxRate.parse(usd, inr, friday, "83"), FxRate.parse(usd, inr, monday, "84")),
        )
        assertEquals(FxRate.parse(usd, inr, friday, "83"), table.rate(usd, inr, LocalDate(2026, 11, 29)))
        assertEquals(FxRate.parse(usd, inr, monday, "84"), table.rate(usd, inr, monday))
        assertEquals(FxRate.parse(usd, inr, monday, "84"), table.rate(usd, inr, LocalDate(2026, 12, 7)))
        assertNull("eight days old is too old", table.rate(usd, inr, LocalDate(2026, 12, 8)))
        assertNull("never a rate from the future", table.rate(usd, inr, LocalDate(2026, 11, 26)))
    }

    @Test
    fun theTableInvertsAPairStoredTheOtherWay() {
        val table = FxRateTable(listOf(FxRate.parse(eur, usd, day, "1.25")))
        assertEquals(FxRate.parse(eur, usd, day, "1.25").inverse(), table.rate(usd, eur, day))
        assertNull("no triangulation", table.rate(eur, inr, day))
    }

    @Test
    fun theTableRejectsTwoRatesForTheSameDay() {
        assertThrows(IllegalArgumentException::class.java) {
            FxRateTable(listOf(FxRate.parse(usd, inr, day, "83"), FxRate.parse(usd, inr, day, "84")))
        }
    }

    @Test
    fun theConverterNeverAssumesOneToOne() {
        val converter = FxConverter(inr, FxRateTable(listOf(FxRate.parse(usd, inr, day, "83.5"))))
        assertEquals(Money(45_000, inr), converter.toHome(Money(45_000, inr), day))
        assertEquals(Money(8_350, inr), converter.toHome(Money(100, usd), day))
        assertNull(converter.toHome(Money(100, eur), day))
        assertNull(FxConverter(inr).toHome(Money(1, usd), day))
    }

    @Test
    fun aRateSourceAnsweringTheWrongPairFailsLoudly() {
        val wrong = FxRateSource { _, _, on -> FxRate.parse(eur, inr, on, "90") }
        assertThrows(IllegalStateException::class.java) { FxConverter(inr, wrong).toHome(Money(1, usd), day) }
    }

    @Test
    fun aLedgerTakesTheDayItsCardBilledThenReferenceRatesThenTheNearestBilledDay() {
        val billedDay = LocalDate(2026, 3, 3)
        val billed = listOf(FxRate.parse(usd, inr, billedDay, "84.2"))
        val reference = FxRateTable(
            listOf(FxRate.parse(usd, inr, billedDay, "84"), FxRate.parse(usd, inr, LocalDate(2026, 3, 5), "84.5")),
        )
        val rates = LedgerRates(billed, reference)
        assertEquals(FxRate.parse(usd, inr, billedDay, "84.2"), rates.rate(usd, inr, billedDay))
        assertEquals(FxRate.parse(usd, inr, LocalDate(2026, 3, 5), "84.5"), rates.rate(usd, inr, LocalDate(2026, 3, 6)))
        val alone = LedgerRates(billed)
        assertEquals(FxRate.parse(usd, inr, billedDay, "84.2"), alone.rate(usd, inr, LocalDate(2026, 3, 9)))
        assertNull(alone.rate(usd, inr, LocalDate(2026, 3, 11)))
        assertNull(alone.rate(eur, inr, billedDay))
    }

    @Test
    fun `a rate the user set wins over a reference rate that day, but not over the card's billed rate`() {
        val day = LocalDate(2026, 3, 12)
        val billed = listOf(FxRate.parse(usd, inr, LocalDate(2026, 3, 10), "84.2"))
        val manual = listOf(FxRate.parse(usd, inr, day, "85"), FxRate.parse(usd, inr, LocalDate(2026, 3, 10), "99"))
        val reference = FxRateTable(listOf(FxRate.parse(usd, inr, day, "83.9")))
        val rates = LedgerRates(billed, reference, manual)

        assertEquals("the user's rate that day", FxRate.parse(usd, inr, day, "85"), rates.rate(usd, inr, day))
        assertEquals(
            "the card's billed rate that day wins",
            FxRate.parse(usd, inr, LocalDate(2026, 3, 10), "84.2"),
            rates.rate(usd, inr, LocalDate(2026, 3, 10)),
        )
        assertEquals(
            "only that day: the next day falls back",
            FxRate.parse(usd, inr, day, "83.9"),
            rates.rate(usd, inr, LocalDate(2026, 3, 13)),
        )
    }
}
