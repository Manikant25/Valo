package com.manikant.valo.core.data.portability

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.StringWriter

@Suppress("StringShouldBeRawString") // CSV lines end in \r\n, which raw strings can't spell.
class CsvWriterTest {

    private fun line(vararg cells: CsvWriter.Cell): String = StringWriter().also {
        CsvWriter(it).row(*cells)
    }.toString()

    @Test
    fun everyFormulaStartIsNeutralised() {
        for (start in listOf("=", "+", "-", "@", "\t", "\r")) {
            assertEquals("'${start}SUM(A1:A9)", CsvWriter.neutralise("${start}SUM(A1:A9)"))
        }
    }

    @Test
    fun ordinaryTextIsLeftAlone() {
        for (value in listOf("Corner Grocer", "", "1 Cafe", "a=b", "café", "'quoted")) {
            assertEquals(value, CsvWriter.neutralise(value))
        }
    }

    @Test
    fun aGuardedCellIsStillQuotedWhenItNeedsTo() {
        assertEquals("\"'=HYPERLINK(\"\"http://x\"\",\"\"y\"\")\"\r\n", line(text("=HYPERLINK(\"http://x\",\"y\")")))
        assertEquals("\"'\rcarriage\"\r\n", line(text("\rcarriage")))
    }

    @Test
    fun numbersAreWrittenAsGiven() {
        assertEquals("12.50,USD,-3\r\n", line(number("12.50"), text("USD"), number("-3")))
    }

    @Test
    fun separatorsQuotesAndNewlinesAreQuoted() {
        assertEquals(
            "\"a,b\",\"say \"\"hi\"\"\",\"two\nlines\",plain\r\n",
            line(text("a,b"), text("say \"hi\""), text("two\nlines"), text("plain")),
        )
    }

    @Test
    fun missingValuesAreEmptyCells() {
        assertEquals(",x,\r\n", line(text(null), text("x"), text(null)))
    }
}
