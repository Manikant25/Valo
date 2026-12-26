package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.TotalKind
import com.manikant.valo.core.data.pipeline.monthReport
import com.manikant.valo.core.data.pipeline.months
import com.manikant.valo.core.data.time.TimeZoneSource
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * #243 QA-42: a persona loads up to the device's "today", never with messages, transactions,
 * statements or card cycles from after it, and its truth is cut to match, so the months that are
 * over still match `totals.json` and the month in progress isn't checked.
 */
class PersonaCutTest {

    private val now = Instant.parse("2026-06-15T12:00:00+05:30")
    private val today = LocalDate(2026, 6, 15)

    private fun TestScope.repository(at: Instant = now) = DefaultPipelineRepository(
        regions = INDIA_PACKS,
        fixtureRegions = INDIA,
        homeCurrency = { Currency.INR },
        store = FakeLedgerStore(),
        sources = emptyList(),
        fixtureFiles = TestFixtures.files,
        statementReader = FakeStatementReader(),
        scope = backgroundScope,
        workDispatcher = StandardTestDispatcher(testScheduler),
        zones = TimeZoneSource.fixed(TimeZone.of("Asia/Kolkata")),
        clock = object : Clock {
            override fun now() = at
        },
    )

    @Test
    fun `nothing after the device's now is loaded`() = runTest {
        val repository = repository()

        repository.loadPersona("salaried")

        val state = repository.state.value
        assertTrue(state.messages.isNotEmpty())
        assertTrue("future messages", state.messages.all { it.message.receivedAt <= now })
        assertTrue("future transactions", state.ledger.transactions.all { it.occurredAt <= now })
        assertTrue("statements not out yet", state.statements.all { it.periodEnd < today })
        assertTrue("future cycles", state.ledger.cycles.all { it.statementDate <= today })
        val truth = state.fixture!!
        assertEquals(today, truth.today)
        assertEquals(truth.messageCount, state.messages.size)
        assertEquals(truth.statementCount, state.statements.size)
        assertEquals(truth.cycleCount, state.ledger.cycles.size)
    }

    @Test
    fun `the months that are over match the truth, and this month isn't checked`() = runTest {
        val repository = repository()

        repository.loadPersona("salaried")

        val state = repository.state.value
        val months = state.months()
        assertEquals(YearMonth(2026, 1)..YearMonth(2026, 6), months.first()..months.last())
        val reports = months.map { state.monthReport(it) }
        val (pending, over) = reports.partition { it.truthPending }
        assertEquals(listOf(YearMonth(2026, 6)), pending.map { it.month })
        assertTrue(pending.single().checks.isEmpty())
        over.forEach { report ->
            assertTrue("${report.month}: no checks", report.checks.any { it.kind == TotalKind.SPENT })
            assertEquals("${report.month}", emptyList<Any>(), report.checks.filter { !it.matches })
        }
    }

    @Test
    fun `on the first of the month the last one is over, its statements out, and it matches`() = runTest {
        // The personas' statements run by calendar month: May's are out on June 1, May 31's alerts in.
        val repository = repository(Instant.parse("2026-06-01T09:00:00+05:30"))

        repository.loadPersona("salaried")

        val state = repository.state.value
        val may = state.monthReport(YearMonth(2026, 5))
        assertFalse(may.truthPending)
        assertEquals(emptyList<Any>(), may.checks.filter { !it.matches })
        assertTrue(state.monthReport(YearMonth(2026, 6)).truthPending)
        assertTrue(state.statements.any { it.periodEnd == LocalDate(2026, 5, 31) })
    }

    @Test
    fun `without a clock the whole year loads`() = runTest {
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

        repository.loadPersona("salaried", withStatements = false)

        assertEquals(12, repository.state.value.months().size)
        assertEquals(null, repository.state.value.fixture!!.today)
    }
}
