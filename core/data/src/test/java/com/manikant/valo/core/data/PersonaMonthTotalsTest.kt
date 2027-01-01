package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.TotalKind
import com.manikant.valo.core.data.pipeline.monthReport
import com.manikant.valo.core.data.pipeline.months
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.TxnKind
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * G2 through the real pipeline: each generator v1 persona's inbox (templates only, no model,
 * nothing confirmed), its statements imported, one category rule per merchant, and the engines'
 * totals next to `totals.json`. Every month matches to the paisa: Spent and Spent by category,
 * Cash in, out and net, Owed and Owed by account, and unexplained.
 *
 * UPI refunds to a bank account read like income ("credited … by UPI from <merchant>"); the
 * ledger recognises them from the purchase they undo, so they subtract from its category.
 */
@RunWith(Parameterized::class)
class PersonaMonthTotalsTest(private val persona: String, private val upiRefunds: Int) {

    @Test
    fun `every month matches the truth to the paisa`() = runTest {
        val repository = DefaultPipelineRepository(
            regions = INDIA_PACKS,
            fixtureRegions = INDIA,
            homeCurrency = { Currency.INR },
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
        reports.forEach { report ->
            assertTrue("${report.month}: no checks", report.checks.map { it.kind }.containsAll(EVERY_TOTAL))
            val off = report.checks.filter { !it.matches }
            assertEquals("${report.month} differs from totals.json", emptyList<Any>(), off)
        }
        val accounts = state.ledger.instruments.filter { it.type == InstrumentType.BANK_ACCOUNT }.map { it.id }.toSet()
        val toAccounts = state.ledger.transactions.filter { it.kind == TxnKind.REFUND && it.instrumentId in accounts }
        val linked = state.ledger.links.filter { it.linkType == LinkType.REFUND_OF }.map { it.fromId }.toSet()
        assertEquals("$persona refunds to a bank account", upiRefunds, toAccounts.size)
        assertTrue("$persona refunds without a purchase", toAccounts.all { it.id in linked })
    }

    companion object {
        private const val TWELVE_MONTHS = 12
        private val EVERY_TOTAL = setOf(
            TotalKind.SPENT,
            TotalKind.CASH_IN,
            TotalKind.CASH_OUT,
            TotalKind.CASH_NET,
            TotalKind.OWED,
            TotalKind.UNEXPLAINED,
        )

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> = listOf(
            arrayOf("salaried", 11),
            arrayOf("freelancer", 3),
            arrayOf("student", 9),
            arrayOf("family", 4),
            arrayOf("investor", 15),
        )
    }
}
