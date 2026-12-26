package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.home.EngineSafeToSpendSource
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.monthReport
import com.manikant.valo.core.data.time.TimeZoneSource
import com.manikant.valo.core.database.StoredInput
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.atStartOfDayIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * #243 P-1: a persona's Owed and safe-to-spend are the same after an app restart. Its truth,
 * statements and card anchors were never stored, so the restart now reads the persona again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PersonaRestartTest {

    private val store = FakeLedgerStore()

    /** 11 December 2026, mid-morning in India. */
    private val clock = object : Clock {
        override fun now(): Instant = LocalDate(2026, 12, 11).atStartOfDayIn(INDIA_ZONE) + 10.hours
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
        zones = TimeZoneSource.fixed(INDIA_ZONE),
        clock = clock,
    )

    private suspend fun TestScope.safeToSpend(pipeline: DefaultPipelineRepository): SafeToSpend =
        EngineSafeToSpendSource(pipeline, clock, StandardTestDispatcher(testScheduler)).safeToSpend.first()

    @Test
    fun `owed and safe-to-spend are the same after a restart`() = runTest {
        val first = pipeline()
        first.loadPersona("salaried")
        runCurrent()
        val before = first.state.value
        val owedBefore = before.monthReport(NOVEMBER).owed
        val safeBefore = safeToSpend(first)
        assertTrue(before.owedAnchors.isNotEmpty())
        assertTrue(safeBefore is SafeToSpend.Available)

        val restarted = pipeline()
        runCurrent()

        val after = restarted.state.value
        assertEquals("salaried", after.fixture?.persona)
        assertEquals(before.owedAnchors, after.owedAnchors)
        assertEquals(before.statements.size, after.statements.size)
        assertEquals(owedBefore, after.monthReport(NOVEMBER).owed)
        assertEquals(safeBefore, safeToSpend(restarted))
    }

    @Test
    fun `the options it was loaded with and the rules changed since are kept`() = runTest {
        val first = pipeline()
        first.loadPersona("student", withStatements = false, withMerchantCorrections = false)
        runCurrent()
        assertTrue(store.storedRules.isEmpty())

        val restarted = pipeline()
        runCurrent()

        assertTrue(restarted.state.value.statements.isEmpty())
        assertTrue(store.storedRules.isEmpty())
        assertEquals(first.state.value.ledger.transactions.size, restarted.state.value.ledger.transactions.size)
    }

    @Test
    fun `a persona stored by an older build, which named none, stays as stored`() = runTest {
        val first = pipeline()
        first.loadPersona("student", withStatements = false)
        runCurrent()
        val stored = store.ledger
        store.saveLedgerInputs(listOf(StoredInput("fixture", "fixture", "{}")))

        val restarted = pipeline()
        runCurrent()

        assertNull(restarted.state.value.fixture)
        assertTrue(restarted.state.value.restored)
        assertEquals(stored.transactions.toSet(), restarted.state.value.ledger.transactions.toSet())
    }

    private companion object {
        val INDIA_ZONE = TimeZone.of("Asia/Kolkata")
        val NOVEMBER = YearMonth(2026, 11)
    }
}
