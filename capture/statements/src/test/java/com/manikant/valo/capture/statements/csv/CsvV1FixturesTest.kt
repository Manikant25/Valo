package com.manikant.valo.capture.statements.csv

import com.manikant.valo.capture.statements.StatementImportResult
import com.manikant.valo.capture.statements.fixtures.V1Statement
import com.manikant.valo.core.model.Direction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Every monthly CSV of the v1 generator imports to the numbers in its `statements.json`. */
class CsvV1FixturesTest {

    @Test
    fun `every v1 statement imports with the generator's balances and totals`() {
        val statements = V1Statement.all
        assertTrue("expected the v1 statements, found ${statements.size}", statements.size >= 100)
        statements.forEach { expected ->
            val statement = when (val result = CsvStatementParser.parse(expected.csv, options = expected.options)) {
                is StatementImportResult.Imported -> result.statement
                is StatementImportResult.Rejected -> fail("$expected rejected: ${result.problem}") as Nothing
            }
            assertEquals("$expected opening", expected.heldOpeningPaise, statement.openingBalance.minor)
            assertEquals("$expected closing", expected.heldClosingPaise, statement.closingBalance.minor)
            assertEquals("$expected period start", expected.periodStart, statement.periodStart)
            assertEquals("$expected period end", expected.periodEnd, statement.periodEnd)
            assertEquals("$expected lines", expected.lineCount, statement.lines.size)
            assertEquals("$expected debits", expected.debitsPaise, statement.total(Direction.DEBIT))
            assertEquals("$expected credits", expected.creditsPaise, statement.total(Direction.CREDIT))
            assertEquals(expected.last4, statement.instrumentLast4)
            assertTrue(statement.balances)
        }
    }

    private fun com.manikant.valo.core.model.Statement.total(direction: Direction): Long =
        lines.filter { it.direction == direction }.sumOf { it.amount.minor }
}
