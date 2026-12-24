package com.manikant.valo.feature.alerts.impl.review

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

class MonthlyReviewScheduleTest {

    private val berlin = TimeZone.of("Europe/Berlin")
    private val newYork = TimeZone.of("America/New_York")
    private val kolkata = TimeZone.of("Asia/Kolkata")

    private fun at(text: String) = Instant.parse(text)

    @Test
    fun `the next run is the next 1st at nine in the user's zone`() {
        // 24 Dec 2026, 10:00 in Berlin → 1 Jan 2027, 09:00 Berlin (08:00 UTC).
        assertEquals(at("2027-01-01T08:00:00Z"), MonthlyReviewSchedule.nextRun(at("2026-12-24T09:00:00Z"), berlin))
        // The same moment in New York is still 24 Dec; its 1 Jan 09:00 is 14:00 UTC.
        assertEquals(at("2027-01-01T14:00:00Z"), MonthlyReviewSchedule.nextRun(at("2026-12-24T09:00:00Z"), newYork))
        // India has no daylight saving: 09:00 IST is 03:30 UTC.
        assertEquals(at("2027-01-01T03:30:00Z"), MonthlyReviewSchedule.nextRun(at("2026-12-24T09:00:00Z"), kolkata))
    }

    @Test
    fun `on the 1st before nine the run is the same morning, after nine next month`() {
        assertEquals(at("2026-12-01T08:00:00Z"), MonthlyReviewSchedule.nextRun(at("2026-12-01T06:00:00Z"), berlin))
        assertEquals(at("2027-01-01T08:00:00Z"), MonthlyReviewSchedule.nextRun(at("2026-12-01T08:00:00Z"), berlin))
    }

    @Test
    fun `daylight saving moves nine o'clock with the zone`() {
        // Berlin is on summer time (UTC+2) on 1 Apr 2026, winter time (UTC+1) on 1 Mar.
        assertEquals(at("2026-04-01T07:00:00Z"), MonthlyReviewSchedule.nextRun(at("2026-03-15T12:00:00Z"), berlin))
        assertEquals(at("2026-03-01T08:00:00Z"), MonthlyReviewSchedule.nextRun(at("2026-02-20T12:00:00Z"), berlin))
    }

    @Test
    fun `the review of last month is due from nine on the 1st to the 3rd, once`() {
        val november = LocalDate(2026, 11, 1)
        assertNull(MonthlyReviewSchedule.dueMonth(at("2026-12-01T07:59:00Z"), berlin, null))
        assertEquals(november, MonthlyReviewSchedule.dueMonth(at("2026-12-01T08:00:00Z"), berlin, null))
        assertEquals(november, MonthlyReviewSchedule.dueMonth(at("2026-12-03T20:00:00Z"), berlin, null))
        assertNull(MonthlyReviewSchedule.dueMonth(at("2026-12-04T08:00:00Z"), berlin, null))
        assertNull(MonthlyReviewSchedule.dueMonth(at("2026-12-02T08:00:00Z"), berlin, "2026-11"))
        assertEquals(november, MonthlyReviewSchedule.dueMonth(at("2026-12-02T08:00:00Z"), berlin, "2026-10"))
    }

    @Test
    fun `the month is the user's month, not UTC's`() {
        // 31 Dec 23:30 UTC is already 1 Jan 05:00 in India, but not yet nine.
        assertNull(MonthlyReviewSchedule.dueMonth(at("2026-12-31T23:30:00Z"), kolkata, null))
        // 1 Jan 04:00 UTC is 09:30 IST: December is due in India, while in New York it is still 31 Dec.
        assertEquals(LocalDate(2026, 12, 1), MonthlyReviewSchedule.dueMonth(at("2027-01-01T04:00:00Z"), kolkata, null))
        assertNull(MonthlyReviewSchedule.dueMonth(at("2027-01-01T04:00:00Z"), newYork, null))
    }

    @Test
    fun `months are written as ISO year and month`() {
        assertEquals("2026-01", MonthlyReviewSchedule.isoMonth(LocalDate(2026, 1, 31)))
        assertEquals("2026-11", MonthlyReviewSchedule.isoMonth(LocalDate(2026, 11, 1)))
    }

    @Test
    fun `quiet hours end at their next end time in the user's zone`() {
        // 23:30 Berlin on 1 Dec → 08:00 Berlin on 2 Dec (07:00 UTC).
        assertEquals(
            at("2026-12-02T07:00:00Z"),
            MonthlyReviewSchedule.quietEnd(
                at("2026-12-01T22:30:00Z"),
                berlin,
                8 * 60,
            ),
        )
        // 06:00 Berlin → 08:00 the same morning.
        assertEquals(
            at("2026-12-01T07:00:00Z"),
            MonthlyReviewSchedule.quietEnd(
                at("2026-12-01T05:00:00Z"),
                berlin,
                8 * 60,
            ),
        )
    }
}
