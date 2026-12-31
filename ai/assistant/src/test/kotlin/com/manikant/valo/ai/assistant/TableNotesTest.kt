package com.manikant.valo.ai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TableNotesTest {

    @Test
    fun `an explanation is wanted only when the question asks for one`() {
        assertTrue(TableNotes.wanted("Compare Oct and Nov in a table, and explain the biggest changes"))
        assertTrue(TableNotes.wanted("Show it as a table. Why did it go up?"))
        assertTrue(TableNotes.wanted("Summarise my spending by month in a table"))
        assertFalse(TableNotes.wanted("Show my spending by category as a table"))
    }

    @Test
    fun `months are ranked by their amounts, Indian grouping included`() {
        val note = TableNotes.months(
            listOf("Oct 2026" to "₹96,627.70", "Nov 2026" to "₹74,708.67", "Dec 2026" to "₹1,02,455.67"),
        )
        assertEquals(
            "Your highest month was Dec 2026 at ₹1,02,455.67, and your lowest was Nov 2026 at ₹74,708.67. " +
                "The biggest change came from Nov 2026 to Dec 2026, up from ₹74,708.67 to ₹1,02,455.67.",
            note,
        )
    }

    @Test
    fun `two months the same say so, and one month has nothing to explain`() {
        assertEquals(
            "Oct 2026 and Nov 2026 came to the same, ₹100.",
            TableNotes.months(listOf("Oct 2026" to "₹100", "Nov 2026" to "₹100")),
        )
        assertNull(TableNotes.months(listOf("Oct 2026" to "₹100")))
    }

    @Test
    fun `the others bucket is never the biggest`() {
        assertEquals(
            "Rent was the biggest at ₹24,000.",
            TableNotes.biggest(listOf("Rent" to "₹24,000", "5 others" to "₹30,000")),
        )
    }

    @Test
    fun `nothing moved between two periods means no note`() {
        assertNull(
            TableNotes.sideBySide(
                listOf("October", "November"),
                listOf(mapOf("Rent" to "₹1"), mapOf("Rent" to "₹1")),
                null,
            ),
        )
    }

    @Test
    fun `a comparison says which came to more, in the result's own words`() {
        assertEquals("Oct was ₹3,000 more (33%) than Nov.", TableNotes.comparison("Oct", "Nov", "₹3,000 more (33%)"))
        assertEquals("Oct and Nov came to the same.", TableNotes.comparison("Oct", "Nov", "the same"))
    }
}
