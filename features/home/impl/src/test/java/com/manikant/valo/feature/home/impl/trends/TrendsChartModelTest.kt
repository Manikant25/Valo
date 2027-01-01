package com.manikant.valo.feature.home.impl.trends

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.home.HomeState
import com.manikant.valo.feature.home.impl.HomePreviewData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendsChartModelTest {

    private fun rupees(major: Long) = Money.ofMajor(major, Currency.INR)

    private val view = TrendsPreviewData.view

    @Test
    fun `the month chart runs to the month's end and carries on at this month's rate`() {
        val chart = view.chart(TrendRange.MONTH)!!
        assertEquals(31, chart.length)
        assertEquals(11, chart.latest)
        assertEquals(rupees(22_400), chart.valueAt(11))
        assertFalse(chart.isProjected(11))
        assertTrue(chart.isProjected(12))
        // The projection starts at today's total and ends at the engine's month-end figure.
        assertEquals(20, chart.projection!!.size)
        assertEquals(rupees(22_400), chart.projection!!.first())
        assertEquals(rupees(57_870), chart.valueAt(30))
        assertEquals(18, chart.percentAt(11))
        assertEquals(rupees(1_582 * 31), chart.usualTotal)
    }

    @Test
    fun `weekly and monthly charts compare each point with their average`() {
        val weeks = view.chart(TrendRange.THREE_MONTHS)!!
        assertEquals(13, weeks.length)
        assertEquals(12, weeks.latest)
        assertNull(weeks.projection)
        assertEquals(9, weeks.peak)
        val year = view.chart(TrendRange.YEAR)!!
        assertEquals(12, year.length)
        assertEquals(view.chart(TrendRange.SIX_MONTHS)!!.values, year.values.takeLast(6))
        assertEquals(Money(year.values.sumOf { it.minor } / 12, Currency.INR), year.usualTotal)
    }

    @Test
    fun `the chart's top is a round number above everything drawn`() {
        val chart = view.chart(TrendRange.MONTH)!!
        assertEquals(rupees(70_000).minor, chart.top)
    }

    @Test
    fun `a range without enough history has no chart`() {
        val short = view.copy(pace = null, weekly = view.weekly.take(1), monthly = emptyList())
        TrendRange.entries.forEach { assertNull(short.chart(it)) }
    }

    @Test
    fun `the page shows trends only once there is something to compare with`() {
        assertEquals(TrendsUiState.Loading, HomeState.Loading.toTrendsState())
        assertEquals(TrendsUiState.NotEnoughHistory, HomeState.Empty.toTrendsState())
        assertEquals(TrendsUiState.NotEnoughHistory, HomeState.Ready(HomePreviewData.snapshot).toTrendsState())
        val quiet = view.copy(pace = null, trends = emptyList())
        assertEquals(
            TrendsUiState.NotEnoughHistory,
            HomeState.Ready(HomePreviewData.snapshot.copy(trends = quiet)).toTrendsState(),
        )
        assertEquals(
            TrendsUiState.Ready(view),
            HomeState.Ready(HomePreviewData.snapshot.copy(trends = view)).toTrendsState(),
        )
    }

    @Test
    fun `trend amounts round to whole units`() {
        assertEquals(rupees(11_688), Money(11_687_69, Currency.INR).wholeUnits())
        assertEquals(rupees(11_687), Money(11_687_49, Currency.INR).wholeUnits())
        assertEquals(rupees(-4), Money(-4_50, Currency.INR).wholeUnits())
    }

    @Test
    fun `early in a month the month chart has no projection and no comparison`() {
        val chart = view.copy(early = true).chart(TrendRange.MONTH)!!
        assertTrue(chart.early)
        assertNull(chart.projection)
        assertNull(chart.percentAt(chart.latest))
        // With no projection the top fits what is drawn.
        assertTrue(chart.top < rupees(70_000).minor)
    }

    @Test
    fun `huge percentages are capped in words`() {
        assertEquals("+42%", signedPercent(42))
        assertEquals("−100%", signedPercent(-100))
        assertEquals("+999%+", signedPercent(2_458))
    }
}
