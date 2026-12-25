package com.manikant.valo.core.data.time

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.FakeLedgerStore
import com.manikant.valo.core.data.FakeStatementReader
import com.manikant.valo.core.data.INDIA
import com.manikant.valo.core.data.INDIA_PACKS
import com.manikant.valo.core.data.TestFixtures
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.rawMessage
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.SpendEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

/**
 * QA-25: the ledger reads days and months in the device's zone, through one [TimeZoneSource],
 * and a zone change moves no stored instant, duplicates nothing and loses nothing. Made-up cash
 * spends entered as quick-adds, dated by their arrival.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceTimeZoneTest {

    private val store = FakeLedgerStore()

    /** A zone the test moves, as the system would on a flight. */
    private class MovableZone(private var current: TimeZone) : TimeZoneSource {
        private val moved = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        override fun zone(): TimeZone = current

        override val changes: Flow<Unit> = moved

        fun moveTo(zone: TimeZone) {
            current = zone
            moved.tryEmit(Unit)
        }
    }

    private fun TestScope.repository(zones: TimeZoneSource) = DefaultPipelineRepository(
        regions = INDIA_PACKS,
        fixtureRegions = INDIA,
        homeCurrency = { Currency.USD },
        store = store,
        sources = emptyList(),
        fixtureFiles = TestFixtures.files,
        statementReader = FakeStatementReader(),
        scope = backgroundScope,
        workDispatcher = StandardTestDispatcher(testScheduler),
        zones = zones,
    )

    private suspend fun DefaultPipelineRepository.spend(at: String, dollars: Long) {
        val message = rawMessage(SourceType.QUICK_ADD, "user", "Coffee $dollars at $at", Instant.parse(at))
        addQuickAdd(
            message,
            ExtractedTransaction(
                rawMessageId = message.id,
                kind = TxnKind.PURCHASE,
                amount = Money.ofMajor(dollars, Currency.USD),
                direction = Direction.DEBIT,
                accountLast4 = null,
                merchant = "Corner Cafe",
                refNo = null,
                balance = null,
                date = null,
                parsedBy = ParsedBy.USER,
                confidence = 1f,
            ),
        )
    }

    private fun DefaultPipelineRepository.day(dollars: Long): LocalDate {
        val ledger = state.value.ledger
        val txn = ledger.transactions.single { it.amount == Money.ofMajor(dollars, Currency.USD) }
        return txn.occurredAt.toLocalDateTime(ledger.snapshot.zone).date
    }

    private fun DefaultPipelineRepository.spentIn(year: Int, month: Int): Long {
        val first = LocalDate(year, month, 1)
        val last = LocalDate(if (month == DECEMBER) year + 1 else year, month % DECEMBER + 1, 1).let {
            LocalDate.fromEpochDays(it.toEpochDays() - 1)
        }
        return SpendEngine(state.value.ledger.snapshot).spent(DateRange(first, last)).total.minor / CENTS
    }

    @Test
    fun `New York - a spend late on the last night of March is March's`() = runTest {
        val repository = repository(TimeZoneSource.fixed(NEW_YORK))
        runCurrent()
        repository.spend("2026-04-01T03:30:00Z", 12) // 23:30 on 31 March in New York
        repository.spend("2026-04-01T04:30:00Z", 7) // 00:30 on 1 April
        runCurrent()

        assertEquals(NEW_YORK, repository.state.value.ledger.snapshot.zone)
        assertEquals(LocalDate(2026, 3, 31), repository.day(12))
        assertEquals(LocalDate(2026, 4, 1), repository.day(7))
        assertEquals(12L to 7L, repository.spentIn(2026, 3) to repository.spentIn(2026, 4))
    }

    @Test
    fun `London - days follow summer time on both sides of the clock change`() = runTest {
        val repository = repository(TimeZoneSource.fixed(LONDON))
        runCurrent()
        repository.spend("2026-03-28T23:30:00Z", 3) // GMT: 23:30 on the 28th
        repository.spend("2026-03-31T23:30:00Z", 5) // BST: 00:30 on 1 April
        repository.spend("2026-10-25T23:30:00Z", 8) // GMT again: 23:30 on the 25th
        runCurrent()

        assertEquals(LocalDate(2026, 3, 28), repository.day(3))
        assertEquals(LocalDate(2026, 4, 1), repository.day(5))
        assertEquals(LocalDate(2026, 10, 25), repository.day(8))
        assertEquals(3L to 5L, repository.spentIn(2026, 3) to repository.spentIn(2026, 4))
    }

    @Test
    fun `Kolkata - a spend just after midnight is the next month's`() = runTest {
        val repository = repository(TimeZoneSource.fixed(KOLKATA))
        runCurrent()
        repository.spend("2026-03-31T18:45:00Z", 4) // 00:15 on 1 April in India
        runCurrent()

        assertEquals(LocalDate(2026, 4, 1), repository.day(4))
        assertEquals(0L to 4L, repository.spentIn(2026, 3) to repository.spentIn(2026, 4))
    }

    @Test
    fun `a zone change moves no instant and counts each spend in exactly one month`() = runTest {
        val zone = MovableZone(NEW_YORK)
        val repository = repository(zone)
        runCurrent()
        repository.spend("2026-04-01T03:30:00Z", 12)
        repository.spend("2026-03-15T12:00:00Z", 20)
        runCurrent()
        val instants = repository.state.value.ledger.transactions.map { it.id to it.occurredAt }
        val stored = store.ledger
        assertEquals(32L to 0L, repository.spentIn(2026, 3) to repository.spentIn(2026, 4))

        zone.moveTo(KOLKATA)
        runCurrent()

        assertEquals(KOLKATA, repository.state.value.ledger.snapshot.zone)
        assertEquals(instants, repository.state.value.ledger.transactions.map { it.id to it.occurredAt })
        assertEquals("nothing is rebuilt or stored again", stored, store.ledger)
        // 03:30Z on 1 April is 09:00 there: April's now, March's no longer, the total unchanged.
        assertEquals(LocalDate(2026, 4, 1), repository.day(12))
        assertEquals(20L to 12L, repository.spentIn(2026, 3) to repository.spentIn(2026, 4))

        // The next rebuild reads in the new zone too.
        repository.spend("2026-04-02T20:00:00Z", 1) // 01:30 on 3 April in India
        runCurrent()
        assertEquals(KOLKATA, repository.state.value.ledger.snapshot.zone)
        assertEquals(LocalDate(2026, 4, 3), repository.day(1))
        assertEquals(20L to 13L, repository.spentIn(2026, 3) to repository.spentIn(2026, 4))
    }

    @Test
    fun `a generator persona keeps India's zone whatever the device's`() = runTest {
        val zone = MovableZone(NEW_YORK)
        val repository = repository(zone)
        runCurrent()
        repository.loadPersona("student", withStatements = false, withMerchantCorrections = false)
        runCurrent()
        assertEquals(KOLKATA, repository.state.value.ledger.snapshot.zone)

        zone.moveTo(LONDON)
        runCurrent()
        assertEquals(KOLKATA, repository.state.value.ledger.snapshot.zone)
    }

    private companion object {
        val NEW_YORK = TimeZone.of("America/New_York")
        val LONDON = TimeZone.of("Europe/London")
        val KOLKATA = TimeZone.of("Asia/Kolkata")
        const val DECEMBER = 12
        const val CENTS = 100
    }
}
