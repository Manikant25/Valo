package com.manikant.valo.ai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Synthetic figures only.
class StreamCheckTest {

    private val check = StreamCheck(listOf("""{"total":"₹2,500","change":"₹400","pct":"16%"}"""))

    @Test
    fun `a number still being written holds the stream at its first digit`() {
        assertEquals(Inspection("You spent ₹".length, null), check.inspect("You spent ₹2", complete = false))
        assertEquals(Inspection("You spent ₹".length, null), check.inspect("You spent ₹2,", complete = false))
        assertEquals(Inspection("You spent ₹".length, null), check.inspect("You spent ₹2,5", complete = false))
        assertEquals(Inspection(16, null), check.inspect("You spent ₹2,500", complete = true))
        val past = "You spent ₹2,500 this"
        assertEquals(Inspection(past.length, null), check.inspect(past, complete = false))
    }

    @Test
    fun `a number from nowhere stops the stream where it starts`() {
        val text = "You spent ₹2,500. That's ₹900 more"
        assertEquals(Inspection(text.indexOf("900"), text.indexOf("900")), check.inspect(text, complete = false))
    }

    @Test
    fun `list markers and constants are not figures`() {
        val list = listOf("Top costs:", "1. Rent", "2. Food", "4. Fuel ₹400", "").joinToString("\n")
        assertEquals(Inspection(list.length, null), check.inspect(list, complete = false))
        assertEquals(Inspection(10, null), check.inspect("Your top 3", complete = true))
    }

    @Test
    fun `the answer keeps the sentences before the bad one, or none when it is the first`() {
        val text = "You spent ₹2,500. That's ₹900 more than usual."
        assertEquals("You spent ₹2,500.", StreamCheck.keepBefore(text, text.indexOf("900")))
        assertNull(StreamCheck.keepBefore(text, text.indexOf("2,500")))
        val table = listOf("Here you go:", "| Month | Spent |", "|---|---|", "| Nov | ₹900 |").joinToString("\n")
        assertEquals("Here you go:\n| Month | Spent |\n|---|---|", StreamCheck.keepBefore(table, table.indexOf("900")))
        // A decimal point is not a sentence's end.
        val decimal = "You spent ₹2,500.50 and ₹77 more."
        assertNull(StreamCheck.keepBefore(decimal, decimal.indexOf("77")))
    }

    @Test
    fun `an answer cut by the ceiling goes back to its last whole sentence`() {
        assertEquals("You spent ₹2,500.", StreamCheck.wholeSentences("You spent ₹2,500. Most of it went on"))
        assertEquals("You spent ₹2,500.", StreamCheck.wholeSentences("You spent ₹2,500."))
        assertEquals("- Rent ₹900", StreamCheck.wholeSentences("- Rent ₹900"))
        assertEquals("| Nov | ₹900 |", StreamCheck.wholeSentences("| Nov | ₹900 |"))
        // Nothing whole to go back to: kept as it is.
        assertEquals("You spent", StreamCheck.wholeSentences("You spent"))
    }
}
