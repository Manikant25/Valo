package com.manikant.valo.feature.assistant.impl

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeakableTextTest {

    private fun speak(markdown: String) = SpeakableText.of(markdown)

    @Test
    fun `amounts say their currency after the number`() {
        assertEquals("You've spent 21,300 rupees so far.", speak("You've spent ₹21,300 so far."))
        assertEquals("Rent is 8,000 rupees.", speak("Rent is Rs. 8,000."))
        assertEquals("It costs 1 dollar.", speak("It costs $1."))
        assertEquals("About 40 euros and 15 pounds.", speak("About €40 and £15."))
        assertEquals("You sent 500 Singapore dollars.", speak("You sent S$500."))
    }

    @Test
    fun `ISO codes before or after the number read as the currency`() {
        assertEquals("1,250 rupees and 20 euros.", speak("INR 1,250 and 20 EUR."))
    }

    @Test
    fun `minor units are named, and a whole fraction is dropped`() {
        assertEquals("12 dollars and 50 cents", speak("$12.50"))
        assertEquals("99 rupees and 5 paise", speak("₹99.05"))
        assertEquals("40 euros", speak("€40.00"))
    }

    @Test
    fun `a minus against the amount is said, a spaced dash is a range`() {
        assertEquals("minus 500 rupees", speak("−₹500"))
        assertEquals("500 rupees to 900 rupees", speak("₹500 – ₹900"))
        assertEquals("1 Dec to 19 Dec", speak("1 Dec – 19 Dec"))
    }

    @Test
    fun `compact amounts keep their scale word`() {
        assertEquals("1.2 lakh rupees and 3 crore rupees.", speak("₹1.2L and ₹3 Cr."))
        assertEquals("4.5 million dollars", speak("$4.5M"))
        assertEquals("15 thousand euros", speak("€15K"))
    }

    @Test
    fun `words that look like markers are left alone`() {
        assertEquals("ATM 500 and ₹ with no number.", speak("ATM 500 and ₹ with no number."))
        assertEquals("9,000 rupees Mobile", speak("₹9,000 Mobile"))
    }

    @Test
    fun `formatting goes and links keep their text`() {
        assertEquals(
            "The biggest part is travel, see the card.",
            speak("The **biggest** part is _travel_, see [the card](https://example.invalid)."),
        )
        assertEquals("Use the tool now.", speak("Use the `tool` ~~now~~."))
    }

    @Test
    fun `headings and list items end with a stop`() {
        val markdown = """
            ## This month
            - Travel ₹9,000
            - EMIs ₹8,500
            1. Pay the card
            > Due soon!
            ---
        """.trimIndent()
        assertEquals(
            "This month. Travel 9,000 rupees. EMIs 8,500 rupees. Pay the card. Due soon!",
            speak(markdown),
        )
    }

    @Test
    fun `a table reads row by row with its headers`() {
        val markdown = """
            | Category | Spent |
            |---|---:|
            | Travel | ₹9,000 |
            | Food |  |
        """.trimIndent()
        assertEquals("Category: Travel, Spent: 9,000 rupees. Category: Food.", speak(markdown))
    }

    @Test
    fun `dots, arrows and emoji don't get read out`() {
        assertEquals("12 payments, 90% covered. Done", speak("12 payments · 90% covered. Done 🎉"))
        assertEquals("Salary to savings", speak("Salary → savings"))
    }

    @Test
    fun `code fences and blank lines are skipped`() {
        val markdown = """
            Before.

            ```

            After.
        """.trimIndent()
        assertEquals("Before. After.", speak(markdown))
    }
}
