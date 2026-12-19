package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.home.DefaultHomeRepository
import com.manikant.valo.core.data.home.HomeState
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.domain.engines.DateRange
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

@OptIn(ExperimentalCoroutinesApi::class)
class HomeRepositoryTest {

    private val store = FakeLedgerStore()

    /** 11 December 2026, mid-morning in India. */
    private val clock = object : Clock {
        override fun now(): Instant = LocalDate(2026, 12, 11).atStartOfDayIn(TimeZone.of("Asia/Kolkata")) + 10.hours
    }

    private fun TestScope.pipeline() = DefaultPipelineRepository(
        regions = INDIA_PACKS,
        fixtureRegions = INDIA,
        homeCurrency = { Currency.INR },
        store = store,
        sources = emptyList(),
        fixtureFiles = TestFixtures.files,
        statementReader = FakeStatementReader(),
        scope = backgroundScope,
        workDispatcher = StandardTestDispatcher(testScheduler),
    )

    private fun TestScope.home(pipeline: DefaultPipelineRepository) = DefaultHomeRepository(
        pipeline = pipeline,
        clock = clock,
        scope = backgroundScope,
        workDispatcher = StandardTestDispatcher(testScheduler),
    )

    @Test
    fun `loading until the stored ledger is read, then empty`() = runTest {
        val home = home(pipeline())
        assertEquals(HomeState.Loading, home.home.value)

        home.awaitLoaded()

        assertEquals(HomeState.Empty, home.home.value)
    }

    @Test
    fun `a loaded persona shows this month so far`() = runTest {
        val pipeline = pipeline()
        val home = home(pipeline)

        pipeline.loadPersona("salaried")
        runCurrent()

        val ready = home.home.value as HomeState.Ready
        assertEquals(DateRange(LocalDate(2026, 12, 1), LocalDate(2026, 12, 11)), ready.snapshot.period)
        assertTrue(ready.snapshot.isCurrentMonth)
        assertTrue(ready.snapshot.spent.total.minor > 0)
    }

    @Test
    fun `after a restart the stored ledger is shown`() = runTest {
        val first = pipeline()
        first.loadPersona("student")
        runCurrent()

        val restarted = home(pipeline())
        restarted.awaitLoaded()

        assertTrue(restarted.home.value is HomeState.Ready)
    }

    @Test
    fun `while the database is still locked Home is loading, not empty`() = runTest {
        pipeline().loadPersona("student")
        runCurrent()
        store.lock()

        val restarted = home(pipeline())
        runCurrent()
        assertEquals(HomeState.Loading, restarted.home.value)

        store.unlock()
        restarted.awaitLoaded()

        assertTrue(restarted.home.value is HomeState.Ready)
    }
}
