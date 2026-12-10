package com.manikant.valo.capture.statements.csv

import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatementDatesTest {

    private val fifthJanuary = LocalDate(2026, 1, 5)

    @Test
    fun `reads day-first numeric dates`() {
        listOf("05/01/2026", "5/1/2026", "05-01-2026", "05.01.2026", "05/01/26", "5-1-26").forEach {
            assertEquals(it, fifthJanuary, StatementDates.parse(it))
        }
    }

    @Test
    fun `reads month names and abbreviations`() {
        listOf("05-Jan-2026", "05 Jan 2026", "05-JAN-26", "5 January 2026", "05 jan, 2026").forEach {
            assertEquals(it, fifthJanuary, StatementDates.parse(it))
        }
        assertEquals(LocalDate(2026, 9, 30), StatementDates.parse("30-Sept-2026"))
    }

    @Test
    fun `reads a leading four-digit year as year first`() {
        assertEquals(fifthJanuary, StatementDates.parse("2026-01-05"))
        assertEquals(fifthJanuary, StatementDates.parse("2026/01/05"))
    }

    @Test
    fun `ignores a trailing time`() {
        assertEquals(fifthJanuary, StatementDates.parse("05/01/2026 14:32:10"))
        assertEquals(fifthJanuary, StatementDates.parse("05/01/2026 02:32 PM"))
        assertEquals(fifthJanuary, StatementDates.parse("2026-01-05T09:15"))
    }

    @Test
    fun `rejects impossible and unrecognised dates`() {
        listOf("31/02/2026", "13/13/2026", "05/01", "Opening Balance", "", "05/Ja/2026", "05/01/202").forEach {
            assertNull(it, StatementDates.parse(it))
        }
    }
}
