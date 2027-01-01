package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.data.home.homeSnapshot
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.domain.engines.DateRange
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Home's snapshot on each generator v1 persona, loaded through the real pipeline (templates only,
 * statements, one rule per merchant). For every month, taken as a whole, it matches `totals.json`
 * to the paisa: Spent and Spent by category, Owed and Owed by account, unexplained, and "really
 * yours" (the month-end balances of the bank accounts, UPI Lite, wallets and cash).
 */
@RunWith(Parameterized::class)
class HomeSnapshotTest(private val persona: String) {

    @Test
    fun `every month matches the truth to the paisa`() = runTest {
        val state = loadedState()
        val truth = requireNotNull(state.fixture)
        val held = truth.instruments.filter { it.type in HELD }.map { it.id }.toSet()

        truth.months.forEach { month ->
            val home = state.homeSnapshot(DateRange(month.month.firstDay, month.month.lastDay))
            val label = "$persona ${month.month}"

            assertEquals("$label spent", month.spent, home.spent.total)
            assertEquals(
                "$label spent by category",
                month.spentByCategory.filterValues { !it.isZero },
                home.spent.byCategory.associate { it.categoryId to it.amount },
            )
            assertEquals("$label channels add up", home.spent.total, home.spent.byChannel.map { it.amount }.sum(INR))
            assertEquals("$label owed", month.owed, home.owed.total)
            assertEquals(
                "$label owed by account",
                month.owedByInstrument.values.filter { !it.isZero }.sorted(),
                home.owed.accounts.map { requireNotNull(it.outstanding) }.filter { !it.isZero }.sorted(),
            )
            assertEquals("$label unexplained", month.unexplained, home.coverage.unexplained)
            assertEquals(
                "$label unexplained items add up",
                home.coverage.unexplained,
                home.coverage.unexplainedItems.map { it.unexplained }.sum(INR),
            )
            val reallyYours = month.balances.filterKeys { it in held }.values.map { it.second }.sum(INR)
            assertEquals("$label really yours", reallyYours, home.reallyYours.total)
            assertTrue("$label every balance known", home.reallyYours.exact)
        }
    }

    @Test
    fun `home shows this month so far, or the latest month with data`() = runTest {
        val state = loadedState()

        val midDecember = state.homeSnapshot(LocalDate(2026, 12, 11))
        assertEquals(DateRange(LocalDate(2026, 12, 1), LocalDate(2026, 12, 11)), midDecember?.period)
        assertEquals(true, midDecember?.isCurrentMonth)
        assertEquals(LocalDate(2026, 12, 11), midDecember?.trends?.asOf)

        val nextYear = state.homeSnapshot(LocalDate(2027, 3, 4))
        assertEquals(DateRange(LocalDate(2026, 12, 1), LocalDate(2026, 12, 31)), nextYear?.period)
        assertEquals(false, nextYear?.isCurrentMonth)
        // A past month has no trends: they are about this month so far.
        assertNull(nextYear?.trends)

        assertNull(PipelineState().homeSnapshot(LocalDate(2026, 12, 11)))
    }

    @Test
    fun `cash, UPI Lite and wallets part-way through a month are estimates`() = runTest {
        val state = loadedState()
        val home = requireNotNull(state.homeSnapshot(LocalDate(2026, 12, 11)))

        val gaps = home.reallyYours.holdings.filter { it.instrument.type in GAP_TYPES }
        assertTrue(gaps.isNotEmpty())
        assertTrue(gaps.all { it.balance != null && !it.exact })
        assertFalse(home.reallyYours.exact)
        assertFalse(home.coverage.exact)
    }

    private suspend fun TestScope.loadedState(): PipelineState {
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
        return repository.state.value
    }

    companion object {
        private val INR = Currency.INR
        private val HELD = setOf(
            InstrumentType.BANK_ACCOUNT,
            InstrumentType.UPI_LITE,
            InstrumentType.WALLET,
            InstrumentType.CASH,
        )
        private val GAP_TYPES = setOf(InstrumentType.CASH, InstrumentType.UPI_LITE, InstrumentType.WALLET)

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun personas(): List<String> = listOf("salaried", "freelancer", "student", "family")
    }
}
