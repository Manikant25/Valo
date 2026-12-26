package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.home.EngineSafeToSpendSource
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.data.home.SetAsideSource
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.domain.engines.SetAsides
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SafeToSpendSourceTest {

    /** 11 December 2026, mid-morning in India. */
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

    private fun TestScope.source(pipeline: DefaultPipelineRepository) =
        EngineSafeToSpendSource(pipeline, clock, StandardTestDispatcher(testScheduler))

    @Test
    fun `nothing loaded means no number`() = runTest {
        val pipeline = pipeline()
        runCurrent()

        assertEquals(SafeToSpend.NotAvailableYet, source(pipeline).safeToSpend.first())
    }

    /**
     * The engine's own golden test sees only the inbox up to the 11th and no cash or wallet
     * balances (₹35,644 a day). Here the persona's cash, UPI Lite and wallet balances are known as
     * well, so more money counts as held.
     */
    @Test
    fun `a salaried persona gets a daily amount until payday`() = runTest {
        val pipeline = pipeline()
        pipeline.loadPersona("salaried")
        runCurrent()

        assertEquals(
            SafeToSpend.Available(today = Money.ofMajor(36_123, Currency.INR), payday = LocalDate(2026, 12, 31)),
            source(pipeline).safeToSpend.first(),
        )
    }

    @Test
    fun `Home keeps back the safety buffer and says so (QA-16)`() = runTest {
        val pipeline = pipeline()
        pipeline.loadPersona("salaried")
        runCurrent()
        val buffer = Money.ofMajor(20_000, Currency.INR)
        val kept = SetAsideSource { flowOf(SetAsides(buffer = buffer)) }

        val safe = EngineSafeToSpendSource(pipeline, clock, StandardTestDispatcher(testScheduler), kept)
            .safeToSpend.first() as SafeToSpend.Available
        // ₹20,000 over the 20 days to payday is ₹1,000 a day less.
        assertEquals(Money.ofMajor(35_123, Currency.INR), safe.today)
        assertEquals(buffer, safe.buffer)
        assertEquals(null, safe.goalSavings)
    }

    @Test
    fun `without a regular payday Home shows no guess`() = runTest {
        val pipeline = pipeline()
        pipeline.loadPersona("freelancer")
        runCurrent()

        assertEquals(SafeToSpend.NotAvailableYet, source(pipeline).safeToSpend.first())
    }
}
