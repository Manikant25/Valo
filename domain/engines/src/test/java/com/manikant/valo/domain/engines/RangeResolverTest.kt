package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.InstrumentType
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Instant

class RangeResolverTest {

    /** Wednesday 10 June 2026, 00:30 in India: still 9 June in UTC. */
    private val now = LocalDateTime.parse("2026-06-10T00:30:00").toInstant(IST)
    private val resolver = RangeResolver(FixedClock(now), IST)

    private fun named(range: NamedRange, payday: Payday? = null) =
        resolver.resolve(RangeSpec.Named(range), payday = payday)

    private fun range(start: String, end: String) = DateRange(date(start), date(end))

    private fun at(local: String) = RangeResolver(FixedClock(LocalDateTime.parse(local).toInstant(IST)), IST)

    @Test
    fun `ranges are read with the device clock in the user's time zone`() {
        assertEquals(date("2026-06-10"), resolver.today())
        assertEquals(range("2026-06-10", "2026-06-10"), named(NamedRange.TODAY))
        assertEquals(range("2026-06-09", "2026-06-09"), named(NamedRange.YESTERDAY))
    }

    @Test
    fun `the same instant is a different day and month in the device's zone`() {
        // 03:30 UTC on 1 April 2026: still 31 March in New York, already 1 April in London (summer time).
        val instant = Instant.parse("2026-04-01T03:30:00Z")
        val newYork = RangeResolver(FixedClock(instant), TimeZone.of("America/New_York"))
        assertEquals(range("2026-03-01", "2026-03-31"), newYork.resolve(RangeSpec.Named(NamedRange.THIS_MONTH)))
        val london = RangeResolver(FixedClock(instant), TimeZone.of("Europe/London"))
        assertEquals(range("2026-04-01", "2026-04-01"), london.resolve(RangeSpec.Named(NamedRange.THIS_MONTH)))
        assertEquals(range("2026-03-01", "2026-03-31"), london.resolve(RangeSpec.Named(NamedRange.LAST_MONTH)))
    }

    @Test
    fun `weeks start on Monday, months and years on the first`() {
        assertEquals(range("2026-06-08", "2026-06-10"), named(NamedRange.THIS_WEEK))
        assertEquals(range("2026-06-01", "2026-06-07"), named(NamedRange.LAST_WEEK))
        assertEquals(range("2026-06-01", "2026-06-10"), named(NamedRange.THIS_MONTH))
        assertEquals(range("2026-05-01", "2026-05-31"), named(NamedRange.LAST_MONTH))
        assertEquals(range("2026-05-12", "2026-06-10"), named(NamedRange.LAST_30_DAYS))
        assertEquals(range("2026-03-13", "2026-06-10"), named(NamedRange.LAST_90_DAYS))
        assertEquals(range("2026-01-01", "2026-06-10"), named(NamedRange.THIS_YEAR))
    }

    @Test
    fun `calendar months, the last N days and custom ranges`() {
        assertEquals(range("2028-02-01", "2028-02-29"), resolver.resolve(RangeSpec.CalendarMonth(2028, Month.FEBRUARY)))
        assertEquals(range("2026-06-04", "2026-06-10"), resolver.resolve(RangeSpec.LastDays(7)))
        assertEquals(
            range("2026-04-03", "2026-04-09"),
            resolver.resolve(RangeSpec.Custom(date("2026-04-03"), date("2026-04-09"))),
        )
    }

    @Test
    fun `the last N days, weeks, months and years roll back from today`() {
        assertEquals(range("2026-06-10", "2026-06-10"), resolver.resolve(RangeSpec.Last(1, PeriodUnit.DAY)))
        assertEquals(range("2026-05-28", "2026-06-10"), resolver.resolve(RangeSpec.Last(2, PeriodUnit.WEEK)))
        assertEquals(range("2025-12-11", "2026-06-10"), resolver.resolve(RangeSpec.Last(6, PeriodUnit.MONTH)))
        assertEquals(range("2025-06-11", "2026-06-10"), resolver.resolve(RangeSpec.Last(1, PeriodUnit.YEAR)))
    }

    @Test
    fun `rolling months and years across month ends and leap days`() {
        // 31 March: a month back is 28 February in a common year, so the month starts on 1 March.
        val march31 = at("2027-03-31T12:00:00")
        assertEquals(range("2027-03-01", "2027-03-31"), march31.resolve(RangeSpec.Last(1, PeriodUnit.MONTH)))
        // 29 February 2028 (leap): a year back has no 29 February, so the year starts on 1 March 2027.
        val leap = at("2028-02-29T09:00:00")
        assertEquals(range("2027-03-01", "2028-02-29"), leap.resolve(RangeSpec.Last(1, PeriodUnit.YEAR)))
        assertEquals(range("2027-09-30", "2028-02-29"), leap.resolve(RangeSpec.Last(5, PeriodUnit.MONTH)))
        // Across new year.
        val january = at("2027-01-05T09:00:00")
        assertEquals(range("2026-10-06", "2027-01-05"), january.resolve(RangeSpec.Last(3, PeriodUnit.MONTH)))
        assertEquals(range("2026-12-30", "2027-01-05"), january.resolve(RangeSpec.Last(7, PeriodUnit.DAY)))
    }

    @Test
    fun `quarters and years are whole calendar periods`() {
        assertEquals(range("2026-04-01", "2026-06-30"), resolver.resolve(RangeSpec.Quarter(2026, 2)))
        assertEquals(range("2026-10-01", "2026-12-31"), resolver.resolve(RangeSpec.Quarter(2026, 4)))
        assertEquals(range("2028-01-01", "2028-12-31"), resolver.resolve(RangeSpec.Year(2028)))
    }

    @Test
    fun `the financial year starts in the region's month`() {
        val india = RangeResolver(FixedClock(now), IST, financialYearStart = Month.APRIL)
        assertEquals(2026, india.currentFinancialYear())
        assertEquals(range("2026-04-01", "2027-03-31"), india.resolve(RangeSpec.FinancialYear(2026)))
        // Australia: July to June. On 10 June 2026 the year that started in July 2025 is still running.
        val australia = RangeResolver(FixedClock(now), TimeZone.of("Australia/Sydney"), Month.JULY)
        assertEquals(2025, australia.currentFinancialYear())
        assertEquals(range("2025-07-01", "2026-06-30"), australia.resolve(RangeSpec.FinancialYear(2025)))
        // No region: the calendar year.
        assertEquals(
            range("2026-01-01", "2026-12-31"),
            resolver.resolve(RangeSpec.FinancialYear(resolver.currentFinancialYear())),
        )
    }

    @Test
    fun `the financial year turns over at midnight in the user's zone`() {
        // 31 March 2027 20:00 UTC: still March in London, already 1 April in India.
        val instant = Instant.parse("2027-03-31T20:00:00Z")
        assertEquals(
            2026,
            RangeResolver(FixedClock(instant), TimeZone.of("Europe/London"), Month.APRIL).currentFinancialYear(),
        )
        assertEquals(2027, RangeResolver(FixedClock(instant), IST, Month.APRIL).currentFinancialYear())
    }

    @Test
    fun `since payday runs from the payday that started this pay period`() {
        val monthEnd = Payday("k-acme", PaydayRule.LastDayOfMonth, inr(1_18_500_00), listOf(date("2026-05-29")))
        assertEquals(range("2026-05-29", "2026-06-10"), named(NamedRange.SINCE_PAYDAY, monthEnd))
        val first = Payday("k-sunita", PaydayRule.DayOfMonth(1), inr(9_000_00), listOf(date("2026-06-01")))
        assertEquals(range("2026-06-01", "2026-06-10"), named(NamedRange.SINCE_PAYDAY, first))
        assertNull(named(NamedRange.SINCE_PAYDAY))
    }

    @Test
    fun `this card cycle starts the day after the last statement`() {
        val card = instrument("card", InstrumentType.CREDIT_CARD, statementDay = 18)
        val other = instrument("other", InstrumentType.CREDIT_CARD, statementDay = 5)
        val cycle = { id: String ->
            resolver.resolve(RangeSpec.Named(NamedRange.THIS_CARD_CYCLE), cards = listOf(card, other), card = id)
        }
        assertEquals(range("2026-05-19", "2026-06-10"), cycle("card"))
        assertEquals(range("2026-06-06", "2026-06-10"), cycle("other"))
        val both = resolver.resolve(RangeSpec.Named(NamedRange.THIS_CARD_CYCLE), cards = listOf(card, other))
        assertEquals("the earliest current cycle covers both", range("2026-05-19", "2026-06-10"), both)
        val moved = CardCycle("card", date("2026-05-20"), date("2026-06-09"), null, null, inr(0))
        assertEquals(
            "a generated cycle wins over the usual day",
            range("2026-05-21", "2026-06-10"),
            resolver.resolve(RangeSpec.Named(NamedRange.THIS_CARD_CYCLE), cards = listOf(card), cycles = listOf(moved)),
        )
        assertNull(resolver.resolve(RangeSpec.Named(NamedRange.THIS_CARD_CYCLE)))
    }

    @Test
    fun `the tools' range names round-trip`() {
        NamedRange.entries.forEach { assertEquals(it, NamedRange.fromWire(it.wire)) }
        assertEquals(NamedRange.SINCE_PAYDAY, NamedRange.fromWire("since_payday"))
        assertNull(NamedRange.fromWire("next_month"))
    }

    private class FixedClock(private val instant: Instant) : Clock {
        override fun now(): Instant = instant
    }
}
