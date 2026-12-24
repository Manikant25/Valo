package com.manikant.valo.ai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonAnswerStreamTest {

    @Test
    fun `a reply that isn't an answer object gives nothing`() {
        assertNull(JsonAnswerStream.valueSoFar(""))
        assertNull(JsonAnswerStream.valueSoFar("{"))
        assertNull(JsonAnswerStream.valueSoFar("""{"ans"""))
        assertNull(JsonAnswerStream.valueSoFar("""{"answer": """))
        assertNull(JsonAnswerStream.valueSoFar("""{"tool": "get_owed", "args": {}}"""))
        assertNull(JsonAnswerStream.valueSoFar("You spent ₹2,500."))
    }

    @Test
    fun `the answer grows as the reply arrives and stops at its closing quote`() {
        assertEquals("", JsonAnswerStream.valueSoFar("""{"answer": """"))
        assertEquals("You spent", JsonAnswerStream.valueSoFar("""{"answer": "You spent"""))
        assertEquals("You spent ₹2,500.", JsonAnswerStream.valueSoFar("""{"answer": "You spent ₹2,500."}"""))
        val spread = """
            {
              "answer" :"Hi."
            }
        """.trimIndent()
        assertEquals("Hi.", JsonAnswerStream.valueSoFar(spread))
    }

    @Test
    fun `leading spaces in the answer are dropped`() {
        assertEquals("", JsonAnswerStream.valueSoFar("""{"answer": "  """))
        assertEquals("Hi", JsonAnswerStream.valueSoFar("""{"answer": "  Hi"""))
    }

    @Test
    fun `escapes are decoded, and wait until they are complete`() {
        assertEquals("Say ", JsonAnswerStream.valueSoFar("""{"answer": "Say \"""))
        assertEquals("Say \"hi\"", JsonAnswerStream.valueSoFar("""{"answer": "Say \"hi\""""))
        val decoded = listOf('a', '\n', 'b', '\\', 'c', '/', 'd', '\t', 'e').joinToString("")
        assertEquals(decoded, JsonAnswerStream.valueSoFar("""{"answer": "a\nb\\c\/d\te"}"""))
        assertEquals("Rs ", JsonAnswerStream.valueSoFar("""{"answer": "Rs \u20"""))
        assertEquals("Rs ₹5", JsonAnswerStream.valueSoFar("""{"answer": "Rs \u20b95"""))
    }

    @Test
    fun `half of an escaped surrogate pair waits for the other half`() {
        assertEquals("Ok ", JsonAnswerStream.valueSoFar("""{"answer": "Ok \ud83d"""))
        assertEquals("Ok 😀", JsonAnswerStream.valueSoFar("""{"answer": "Ok \ud83d\ude00"}"""))
    }

    @Test
    fun `every reply's answer starts with the answer of any shorter part of it`() {
        val reply = """{"answer": "You owe \"₹2,500\"\non 2 cards \u2014 due \ud83d\udcc5 soon."}"""
        var last = ""
        for (end in reply.indices) {
            val value = JsonAnswerStream.valueSoFar(reply.substring(0, end + 1)) ?: continue
            assertTrue("$last → $value", value.startsWith(last))
            last = value
        }
        val expected = """
            You owe "₹2,500"
            on 2 cards — due 📅 soon.
        """.trimIndent()
        assertEquals(expected, last)
    }
}
