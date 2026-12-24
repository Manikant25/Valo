package com.manikant.valo.ai.assistant.review

import org.junit.Assert.assertEquals
import org.junit.Test

class ReviewChecksTest {

    private val sources = listOf(
        "In November you spent €880 across 42 transactions.",
        "Groceries took the most at €300 (34%), then dining out (€150).",
        "Your Holiday Fund goal has €300 of €1,000 (30%).",
    )

    @Test
    fun `names inside a sentence must be the facts' own`() {
        assertEquals(emptyList<String>(), ReviewChecks.unknownNames("In November your Holiday Fund grew.", sources))
        assertEquals(listOf("Megamart"), ReviewChecks.unknownNames("Most went to groceries at Megamart.", sources))
    }

    @Test
    fun `a sentence may open with a common word or a fact's word, not a new name`() {
        assertEquals(emptyList<String>(), ReviewChecks.unknownNames("Overall it was calm. Groceries led.", sources))
        assertEquals(listOf("Netflix"), ReviewChecks.unknownNames("Netflix went up.", sources))
    }

    @Test
    fun `month and day names are always allowed`() {
        assertEquals(emptyList<String>(), ReviewChecks.unknownNames("Compared with October, Monday was busy.", sources))
    }
}
