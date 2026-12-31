package com.manikant.valo.domain.tools

import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.PeriodUnit
import com.manikant.valo.domain.engines.RangeSpec
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PeriodParserTest {

    /** Saturday 26 December 2026. */
    private val parser = PeriodParser(LocalDate(2026, 12, 26), Month.APRIL)

    private fun specs(question: String, vararg earlier: String) = parser.parse(question, earlier.toList()).periods.map {
        it.spec
    }

    private fun spec(question: String, vararg earlier: String) = specs(question, *earlier).single()

    private fun days(question: String, vararg earlier: String): DateRange? = parser.looked(spec(question, *earlier))

    private fun range(start: String, end: String) = DateRange(LocalDate.parse(start), LocalDate.parse(end))

    private fun named(range: NamedRange) = RangeSpec.Named(range)

    @Test
    fun `the last N days, weeks, months and years`() {
        assertEquals(RangeSpec.Last(6, PeriodUnit.MONTH), spec("how much I spent in last 6 months"))
        assertEquals(RangeSpec.Last(6, PeriodUnit.MONTH), spec("what did we spend over the last six months"))
        assertEquals(RangeSpec.Last(2, PeriodUnit.WEEK), spec("how much did i spend in the last 2 weeks"))
        assertEquals(RangeSpec.Last(45, PeriodUnit.DAY), spec("how much in the last 45 days"))
        assertEquals(RangeSpec.Last(14, PeriodUnit.DAY), spec("spending past 14 days"))
        assertEquals(range("2026-06-27", "2026-12-26"), days("total spend last 6 months?"))
        assertEquals(range("2025-12-27", "2026-12-26"), days("how much did i spend in the last year"))
    }

    @Test
    fun `periods that are named ranges are given as their names`() {
        assertEquals(named(NamedRange.LAST_30_DAYS), spec("spend in the last 30 days"))
        assertEquals(named(NamedRange.LAST_90_DAYS), spec("last 90 days spend"))
        assertEquals(named(NamedRange.THIS_MONTH), spec("how much did I spend in December?"))
        assertEquals(named(NamedRange.LAST_MONTH), spec("november spending"))
        assertEquals(named(NamedRange.THIS_YEAR), spec("spending in 2026"))
        assertEquals(named(NamedRange.YESTERDAY), spec("what did i spend on christmas day"))
        assertEquals(named(NamedRange.LAST_WEEK), spec("how much did i spend last week"))
        assertEquals(named(NamedRange.SINCE_PAYDAY), spec("spent since payday"))
    }

    @Test
    fun `a rolling period keeps a rolling name when a calendar one has the same days`() {
        // On 30 July this month is 30 days long.
        val july30 = PeriodParser(LocalDate(2026, 7, 30))
        assertEquals(
            named(NamedRange.LAST_30_DAYS),
            july30.parse("why so low? last 30 days please").periods.single().spec,
        )
        assertEquals(named(NamedRange.THIS_MONTH), july30.parse("spent in july").periods.single().spec)
    }

    @Test
    fun `named months are the latest that has started`() {
        assertEquals(RangeSpec.CalendarMonth(2026, Month.MARCH), spec("how much did I spend in March?"))
        assertEquals(RangeSpec.CalendarMonth(2026, Month.SEPTEMBER), spec("how much did i spend in sept"))
        assertEquals(RangeSpec.CalendarMonth(2026, Month.MAY), spec("total spent in may 2026"))
        assertEquals(RangeSpec.CalendarMonth(2025, Month.MARCH), spec("how much did I spend in March last year?"))
        assertEquals(RangeSpec.CalendarMonth(2025, Month.DECEMBER), spec("how much did i spend in december last year"))
        // In March, "December" is last December.
        val march = PeriodParser(LocalDate(2027, 3, 4))
        assertEquals(
            RangeSpec.CalendarMonth(2026, Month.DECEMBER),
            march.parse("spent in december").periods.single().spec,
        )
    }

    @Test
    fun `may is a month only when the words make it one`() {
        assertTrue(parser.parse("may i ask how much is left").isEmpty)
        assertEquals(RangeSpec.CalendarMonth(2026, Month.MAY), spec("did i spend a lot in may"))
    }

    @Test
    fun `from-to ranges, since a day, and single days`() {
        assertEquals(
            RangeSpec.Custom(LocalDate(2026, 11, 1), LocalDate(2026, 11, 15)),
            spec("from 1 to 15 november how much did i spend"),
        )
        assertEquals(
            RangeSpec.Custom(LocalDate(2026, 12, 5), LocalDate(2026, 12, 20)),
            spec("spending between 5th dec and 20th dec"),
        )
        assertEquals(
            RangeSpec.Custom(LocalDate(2026, 7, 1), LocalDate(2026, 9, 30)),
            spec("how much did i spend from july to september"),
        )
        assertEquals(
            RangeSpec.Custom(LocalDate(2026, 4, 1), LocalDate(2026, 6, 30)),
            spec("how much did i spend in summer (apr to jun)"),
        )
        assertEquals(
            RangeSpec.Custom(LocalDate(2026, 10, 10), LocalDate(2026, 12, 26)),
            spec("how much have i spent since 10 october"),
        )
        assertEquals(
            RangeSpec.Custom(LocalDate(2026, 11, 14), LocalDate(2026, 11, 14)),
            spec("what did i pay on 14 november"),
        )
        assertEquals(
            RangeSpec.Custom(LocalDate(2026, 12, 14), LocalDate(2026, 12, 14)),
            spec("what was that charge on the 14th"),
        )
        assertEquals(
            RangeSpec.Custom(LocalDate(2026, 12, 8), LocalDate(2026, 12, 14)),
            spec("spend in the 2nd week of december"),
        )
    }

    @Test
    fun `a range across new year starts in the year before`() {
        val january = PeriodParser(LocalDate(2027, 1, 10))
        assertEquals(
            RangeSpec.Custom(LocalDate(2026, 12, 20), LocalDate(2027, 1, 5)),
            january.parse("from 20 december to 5 january").periods.single().spec,
        )
        assertEquals(
            RangeSpec.Custom(LocalDate(2026, 11, 1), LocalDate(2027, 1, 31)),
            january.parse("nov to jan").periods.single().spec,
        )
    }

    @Test
    fun `quarters, halves and financial years`() {
        assertEquals(RangeSpec.Quarter(2026, 4), spec("how much did i spend this quarter"))
        assertEquals(RangeSpec.Quarter(2026, 3), spec("last quarter spending?"))
        assertEquals(RangeSpec.Quarter(2026, 2), spec("how much did we spend in Q2"))
        assertEquals(RangeSpec.FinancialYear(2026), spec("how much have i spent this financial year"))
        assertEquals(range("2026-04-01", "2026-12-26"), days("how much have i spent this financial year"))
        assertEquals(RangeSpec.FinancialYear(2025), spec("spend last fy"))
        assertEquals(
            RangeSpec.Custom(LocalDate(2026, 1, 1), LocalDate(2026, 6, 30)),
            spec("total spend in the first half of the year"),
        )
        // In February, last quarter is last year's Q4.
        val february = PeriodParser(LocalDate(2027, 2, 2))
        assertEquals(RangeSpec.Quarter(2026, 4), february.parse("last quarter").periods.single().spec)
    }

    @Test
    fun `the financial year follows the region, not India`() {
        val calendar = PeriodParser(LocalDate(2026, 12, 26))
        assertEquals(
            range("2026-01-01", "2026-12-26"),
            calendar.looked(calendar.parse("this financial year").periods.single().spec),
        )
        val australia = PeriodParser(LocalDate(2026, 12, 26), Month.JULY)
        assertEquals(
            range("2026-07-01", "2026-12-26"),
            australia.looked(australia.parse("this fiscal year").periods.single().spec),
        )
        val beforeJuly = PeriodParser(LocalDate(2026, 3, 10), Month.JULY)
        assertEquals(RangeSpec.FinancialYear(2025), beforeJuly.parse("this financial year").periods.single().spec)
    }

    @Test
    fun `comparisons give both periods`() {
        val months = parser.parse("november vs october spending")
        assertTrue(months.compare)
        assertEquals(
            listOf(named(NamedRange.LAST_MONTH), RangeSpec.CalendarMonth(2026, Month.OCTOBER)),
            months.periods.map {
                it.spec
            },
        )
        assertEquals(
            listOf(RangeSpec.CalendarMonth(2026, Month.MAY), RangeSpec.CalendarMonth(2026, Month.OCTOBER)),
            specs("did i spend more in may or october"),
        )
        assertEquals(
            listOf(RangeSpec.Quarter(2026, 4), RangeSpec.Quarter(2026, 3)),
            specs("fuel this quarter vs last quarter"),
        )
        assertEquals(
            listOf(named(NamedRange.THIS_MONTH), RangeSpec.CalendarMonth(2025, Month.DECEMBER)),
            specs("this december vs last december"),
        )
        assertEquals(
            listOf(
                RangeSpec.Custom(LocalDate(2026, 9, 1), LocalDate(2026, 11, 30)),
                RangeSpec.Custom(LocalDate(2026, 6, 1), LocalDate(2026, 8, 31)),
            ),
            specs("compare last 3 months with the 3 before"),
        )
    }

    @Test
    fun `follow-ups shift or keep the earlier period`() {
        assertEquals(
            RangeSpec.Last(6, PeriodUnit.MONTH),
            spec("what about 6 months?", "how much did i spend in the last 30 days"),
        )
        assertEquals(named(NamedRange.LAST_MONTH), spec("and last month?", "how much did i spend on food this month"))
        assertEquals(
            RangeSpec.CalendarMonth(2026, Month.OCTOBER),
            spec("and the month before?", "how much did i spend last month"),
        )
        assertEquals(
            RangeSpec.Custom(LocalDate(2026, 12, 7), LocalDate(2026, 12, 13)),
            spec("and the week before?", "how much did i spend last week"),
        )
        val kept = parser.parse("only groceries", listOf("how much did we spend last month"))
        assertTrue(kept.carried)
        assertEquals(named(NamedRange.LAST_MONTH), kept.periods.single().spec)
        assertEquals(named(NamedRange.THIS_YEAR), spec("without the emis?", "what did we spend this year"))
        // A new, longer question with no period doesn't take the last one.
        assertTrue(parser.parse("how much did i spend on food at restaurants", listOf("spent last month")).isEmpty)
    }

    @Test
    fun `words that aren't periods are left alone`() {
        assertTrue(parser.parse("what do i owe on my cards").isEmpty)
        assertTrue(parser.parse("can i afford a 5000 phone").isEmpty)
        assertTrue(parser.parse("what's due next month").isEmpty)
        assertFalse(parser.parse("food vs shopping last month").periods.size > 1)
    }

    @Test
    fun `comparing the last 2 months, weeks or years is the last whole one against the one before`() {
        val months = parser.parse("is my grocery spend going up? compare last 2 months")
        assertTrue(months.compare)
        assertEquals(
            listOf(named(NamedRange.LAST_MONTH), RangeSpec.CalendarMonth(2026, Month.OCTOBER)),
            months.periods.map { it.spec },
        )
        assertEquals(
            listOf(named(NamedRange.LAST_WEEK), RangeSpec.Custom(LocalDate(2026, 12, 7), LocalDate(2026, 12, 13))),
            specs("compare my last two weeks"),
        )
        assertEquals(listOf(RangeSpec.Year(2025), RangeSpec.Year(2024)), specs("last 2 years vs each other"))
        // January: the month before last month is last year's November.
        val january = PeriodParser(LocalDate(2027, 1, 10))
        assertEquals(
            listOf(named(NamedRange.LAST_MONTH), RangeSpec.CalendarMonth(2026, Month.NOVEMBER)),
            january.parse("compare the last 2 months").periods.map { it.spec },
        )
    }

    @Test
    fun `the month before in the same question is the one before the period it names`() {
        val lastMonth = listOf(named(NamedRange.LAST_MONTH), RangeSpec.CalendarMonth(2026, Month.OCTOBER))
        assertEquals(lastMonth, specs("compare last month with the month before"))
        assertEquals(lastMonth, specs("how does last month compare with the month before?"))
        assertEquals(lastMonth, specs("how does my spending last month compare with the month before that?"))
        assertEquals(lastMonth, specs("how much did i spend last month compared to the previous month?"))
        // On its own, "the previous month" is still last month.
        assertEquals(named(NamedRange.LAST_MONTH), spec("how much did i spend in the previous month"))
        assertEquals(
            listOf(named(NamedRange.LAST_WEEK), RangeSpec.Custom(LocalDate(2026, 12, 7), LocalDate(2026, 12, 13))),
            specs("last week vs the week before"),
        )
        // With no period of its own, a follow-up's "the month before" still shifts the earlier question's.
        assertEquals(
            RangeSpec.CalendarMonth(2026, Month.OCTOBER),
            spec("compare that with the month before", "how much did i spend last month"),
        )
    }

    @Test
    fun `the last 2 months without comparing words stay one period`() {
        assertEquals(RangeSpec.Last(2, PeriodUnit.MONTH), spec("how much did i spend in the last 2 months"))
        assertEquals(RangeSpec.Last(2, PeriodUnit.MONTH), spec("did i spend more than 5000 in the last 2 months"))
        assertEquals(RangeSpec.Last(3, PeriodUnit.MONTH), spec("compare the last 3 months"))
    }
}
