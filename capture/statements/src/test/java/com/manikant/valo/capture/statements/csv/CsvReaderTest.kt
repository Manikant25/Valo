package com.manikant.valo.capture.statements.csv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvReaderTest {

    /** Reads [text] written with `'` for `"`, so the tests need no escaping. */
    private fun read(text: String, delimiter: Char = ',') = CsvReader.read(text.replace('\'', '"'), delimiter)

    @Test
    fun `splits plain fields and records`() {
        assertEquals(listOf(listOf("a", "b", "c"), listOf("1", "2", "3")), read("a,b,c\n1,2,3\n"))
    }

    @Test
    fun `keeps commas and quotes inside quoted fields`() {
        assertEquals(listOf(listOf("1,23,456.78", "say \"hi\"", "x")), read("'1,23,456.78','say ''hi''',x"))
    }

    @Test
    fun `allows line breaks inside quoted fields`() {
        assertEquals(listOf(listOf("UPI/CHAI\nCORNER", "5")), read("'UPI/CHAI\nCORNER',5"))
    }

    @Test
    fun `accepts CRLF, CR and a missing final line end`() {
        assertEquals(listOf(listOf("a"), listOf("b"), listOf("c")), read("a\r\nb\rc"))
    }

    @Test
    fun `keeps empty fields, including a trailing one`() {
        assertEquals(listOf(listOf("", "x", ""), listOf("")), read(",x,\n''"))
    }

    @Test
    fun `drops a byte-order mark`() {
        assertEquals(listOf(listOf("Date", "Amount")), read("${Char(0xFEFF)}Date,Amount"))
    }

    @Test
    fun `uses another delimiter when asked`() {
        assertEquals(listOf(listOf("a,b", "c")), read("a,b;c", delimiter = ';'))
    }

    @Test
    fun `is lenient with stray quotes`() {
        assertEquals(listOf(listOf("5\" pipe", "ab")), read("5' pipe,'a'b"))
    }

    @Test
    fun `tells when the text ends inside a quoted field`() {
        assertFalse(CsvReader.readChecked("a,'1,000.00'\n".replace('\'', '"')).endsInsideQuotes)
        assertTrue(CsvReader.readChecked("a,'1,0".replace('\'', '"')).endsInsideQuotes)
    }
}
