package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.data.home.EngineSafeToSpendSource
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.data.home.homeSnapshot
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.domain.engines.DateRange
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * #243 QA-06: a euro home currency over a rupee money map, with daily rates off (the default).
 * Nothing can be converted, so Home must show the rupees it couldn't count, never €0 as if the
 * money weren't there. The salaried generator persona stands in for the user's data, its ledger
 * switched to a euro home currency (a persona always loads in its own).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeWithoutRatesTest {

    private val clock = object : Clock {
        override fun now(): Instant = LocalDate(2026, 12, 11).atStartOfDayIn(TimeZone.of("Asia/Kolkata")) + 10.hours
    }

    private fun TestScope.pipeline() = DefaultPipelineRepository(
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

    /** The persona's ledger with every total in euros and no rates. */
    private suspend fun TestScope.inEuros(): Pair<DefaultPipelineRepository, PipelineState> {
        val pipeline = pipeline()
        pipeline.loadPersona("salaried")
        runCurrent()
        val state = pipeline.state.value
        return pipeline to state.copy(ledger = state.ledger.copy(homeCurrency = Currency.EUR))
    }

    @Test
    fun `every card shows the rupees it couldn't convert instead of a euro zero`() = runTest {
        val (_, state) = inEuros()
        val truth = requireNotNull(state.fixture)
        val november = truth.months.single { it.month.firstDay == LocalDate(2026, 11, 1) }
        val home = state.homeSnapshot(DateRange(november.month.firstDay, november.month.lastDay))
        val zero = Money.zero(Currency.EUR)

        assertEquals(zero, home.spent.total)
        assertEquals(listOf(november.spent), home.spent.notCounted)
        assertTrue(home.spent.countedNothing)
        assertTrue(home.spent.notCountedCount > 0)

        assertEquals(0, home.coverage.percent)
        assertEquals(listOf(november.spent), home.coverage.notConverted)

        val held =
            setOf(InstrumentType.BANK_ACCOUNT, InstrumentType.UPI_LITE, InstrumentType.WALLET, InstrumentType.CASH)
        val ids = truth.instruments.filter { it.type in held }.map { it.id }.toSet()
        val balances = november.balances.filterKeys { it in ids }.values.map { it.second }.sum(Currency.INR)
        assertEquals(zero, home.reallyYours.total)
        assertEquals(listOf(balances), home.reallyYours.notCounted)
        assertTrue(home.reallyYours.countedNothing)

        assertEquals(zero, home.owed.total)
        assertEquals(listOf(november.owed), home.owed.notCounted)
        assertTrue(home.owed.countedNothing)
    }

    @Test
    fun `safe to spend says it is incomplete instead of a euro zero`() = runTest {
        val (real, state) = inEuros()
        val pipeline = object : PipelineRepository by real {
            override val state: StateFlow<PipelineState> = MutableStateFlow(state)
        }

        val safe = EngineSafeToSpendSource(pipeline, clock, StandardTestDispatcher(testScheduler)).safeToSpend.first()

        safe as SafeToSpend.Incomplete
        assertTrue(safe.balances.isNotEmpty())
        assertTrue(safe.balances.all { it.currency == Currency.INR })
    }
}
