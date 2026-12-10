package com.manikant.valo.core.data

import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.TotalKind
import com.manikant.valo.core.data.pipeline.monthReport
import com.manikant.valo.core.data.pipeline.months
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * What the month view shows for each generator v1 persona: its inbox through the real pipeline
 * (templates only, no model, nothing confirmed), its statements imported, one category rule per
 * merchant, and the engines' totals next to `totals.json`.
 *
 * Most months match to the paisa. In every other month exactly one thing is off: a UPI refund to
 * a bank account reads like income ("credited … by UPI from <merchant>"), so its purchase isn't
 * reduced and the same amount shows up as money in (the known ledger gap from #73). Spent, cash
 * in and cash out are then all high by the refunds' sum, and the refunded categories by their
 * share of it; Owed and unexplained match.
 */
@RunWith(Parameterized::class)
class PersonaMonthTotalsTest(private val persona: String, private val exactMonths: Int) {

    @Test
    fun `month totals match the truth except for refunds read as income`() = runTest {
        val repository = DefaultPipelineRepository(
            store = FakeLedgerStore(),
            sources = emptyList(),
            fixtureFiles = TestFixtures.files,
            statementReader = FakeStatementReader(),
            scope = backgroundScope,
            workDispatcher = StandardTestDispatcher(testScheduler),
        )
        repository.loadPersona(persona)
        val state = repository.state.value

        val reports = state.months().map { state.monthReport(it) }

        assertEquals(TWELVE_MONTHS, reports.size)
        assertTrue(reports.all { it.usesFixtureBalances })
        val exact = reports.filter { report -> report.checks.all { it.matches } }
        assertEquals("$persona months matching to the paisa", exactMonths, exact.size)
        (reports - exact.toSet()).forEach { report ->
            val off = report.checks.filter { !it.matches }
            assertEquals("${report.month}: $off", REFUND_READ_AS_INCOME, off.map { it.kind }.toSet())
            val byCategory = off.filter { it.kind == TotalKind.SPENT_BY_CATEGORY }.map {
                it.actual.minor -
                    it.expected.minor
            }
            val totals = off.filter {
                it.kind != TotalKind.SPENT_BY_CATEGORY
            }.map { it.actual.minor - it.expected.minor }
            assertTrue("${report.month}: $off", byCategory.all { it > 0L })
            assertEquals("${report.month}: $off", setOf(byCategory.sum()), totals.toSet())
        }
    }

    companion object {
        private const val TWELVE_MONTHS = 12
        private val REFUND_READ_AS_INCOME =
            setOf(TotalKind.SPENT, TotalKind.SPENT_BY_CATEGORY, TotalKind.CASH_IN, TotalKind.CASH_OUT)

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> = listOf(
            arrayOf("salaried", 5),
            arrayOf("freelancer", 9),
            arrayOf("student", 6),
            arrayOf("family", 8),
        )
    }
}
