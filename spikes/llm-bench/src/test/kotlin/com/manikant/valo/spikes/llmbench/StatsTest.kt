package com.manikant.valo.spikes.llmbench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StatsTest {

    @Test
    fun `median of odd and even counts`() {
        assertEquals(2.0, Stats.median(listOf(3.0, 1.0, 2.0)), 0.0)
        assertEquals(2.5, Stats.median(listOf(4.0, 1.0, 2.0, 3.0)), 0.0)
    }

    @Test
    fun `median of nothing is an error`() {
        assertThrows(IllegalArgumentException::class.java) { Stats.median(emptyList()) }
    }

    @Test
    fun `summary has median, min, max and count`() {
        assertEquals(Summary(median = 5.0, min = 1.0, max = 9.0, n = 3), Stats.summarize(listOf(9.0, 1.0, 5.0)))
    }

    @Test
    fun `per second handles zero time`() {
        assertEquals(20.0, Stats.perSecond(10, 500.0), 1e-9)
        assertEquals(0.0, Stats.perSecond(10, 0.0), 0.0)
    }
}
