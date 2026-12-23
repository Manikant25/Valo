package com.manikant.valo.core.common.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ReportSubjectTest {

    @Test
    fun `transaction ids and named totals are accepted`() {
        val hash = "9ed0e78f550165d081395b7d6592a546c92b51f3593f2b7abd6c9b5777345658"
        assertEquals(hash, ReportSubject.transaction(hash).id)
        assertEquals("home.spent@2026-12", ReportSubject.total("home.spent", "2026-12").id)
        assertEquals("home.coverage", ReportSubject.total("home.coverage").id)
    }

    @Test
    fun `free text, amounts and merchant names are refused`() {
        listOf(
            "",
            "Coffee House",
            "$12.50",
            "€ 1 234,56",
            "1,480",
            "1480",
            "12.50",
            "spent at grocery store",
            "a".repeat(ReportSubject.MAX_ID_LENGTH + 1),
            "line\nbreak",
        ).forEach { id ->
            assertThrows(id, IllegalArgumentException::class.java) { ReportSubject.transaction(id) }
        }
    }

    @Test
    fun `codes round trip`() {
        NumberProblem.entries.forEach { assertEquals(it, NumberProblem.fromCode(it.code)) }
        ReportSubject.Type.entries.forEach { assertEquals(it, ReportSubject.Type.fromCode(it.code)) }
    }
}
