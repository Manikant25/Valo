package com.manikant.valo.core.data

import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.SpendEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The confirm-and-label screen's decisions, stored and applied to the ledger the engines read. */
@OptIn(ExperimentalCoroutinesApi::class)
class InstrumentChoicesRepositoryTest {

    private val store = FakeLedgerStore()

    private fun TestScope.repository() = DefaultPipelineRepository(
        store = store,
        sources = emptyList(),
        fixtureFiles = TestFixtures.files,
        statementReader = FakeStatementReader(),
        scope = backgroundScope,
        workDispatcher = StandardTestDispatcher(testScheduler),
        regions = INDIA_PACKS,
        fixtureRegions = INDIA,
    )

    @Test
    fun `a confirmed label and type are stored, shown and kept by every later rebuild`() = runTest {
        val repository = repository().apply { loadPersona("salaried") }
        val card = repository.state.value.ledger.instruments.first { it.type == InstrumentType.CREDIT_CARD }
        val confirmed = card.copy(label = "Travel card", statementDay = 3, dueDay = 23, confirmedByUser = true)

        repository.decideInstrument(InstrumentChoice(confirmed))

        assertEquals(listOf(InstrumentChoice(confirmed)), store.choices.values.toList())
        assertEquals(listOf(InstrumentChoice(confirmed)), repository.state.value.instrumentChoices)
        assertEquals(confirmed, repository.state.value.ledger.instrument(card.id))
        assertEquals(store.ledger.instruments, repository.state.value.ledger.instruments)

        // Another decision rebuilds the ledger again: the first one still holds.
        val account = repository.state.value.ledger.instruments.first { it.type == InstrumentType.BANK_ACCOUNT }
        repository.decideInstrument(InstrumentChoice(account.copy(label = "Salary", confirmedByUser = true)))
        assertEquals(confirmed, repository.state.value.ledger.instrument(card.id))
    }

    @Test
    fun `an account that is not the user's leaves the ledger, and the totals change`() = runTest {
        val repository = repository().apply { loadPersona("salaried") }
        val before = repository.state.value
        val target = transferAccount(before)
        val transfersBefore = before.ledger.transactions.count { it.kind == TxnKind.INTERNAL_TRANSFER }

        repository.decideInstrument(InstrumentChoice(target, notMine = true))

        val after = repository.state.value
        assertNull(after.ledger.instrument(target.id))
        assertTrue(after.ledger.transactionsOn(target.id).isEmpty())
        assertTrue(after.ledger.transactions.count { it.kind == TxnKind.INTERNAL_TRANSFER } < transfersBefore)
        assertNotEquals(spentInTheYear(before), spentInTheYear(after))

        repository.forgetInstrumentChoice(target.id)

        assertTrue(store.choices.isEmpty())
        assertEquals(before.ledger.transactions, repository.state.value.ledger.transactions)
        assertEquals(spentInTheYear(before), spentInTheYear(repository.state.value))
    }

    @Test
    fun `merging pins the target as it is, so the merge holds across rebuilds`() = runTest {
        val repository = repository().apply { loadPersona("salaried") }
        val (kept, gone) = repository.state.value.ledger.instruments.filter { it.type == InstrumentType.BANK_ACCOUNT }

        repository.decideInstrument(InstrumentChoice(gone, mergedInto = kept.id))

        assertEquals(setOf(kept.id, gone.id), store.choices.keys)
        assertFalse("pinned, not confirmed", store.choices.getValue(kept.id).instrument.confirmedByUser)
        val ledger = repository.state.value.ledger
        assertNull(ledger.instrument(gone.id))
        assertTrue(ledger.transactionsOn(gone.id).isEmpty())
        assertTrue(ledger.transactionsOn(kept.id).isNotEmpty())

        repository.decideInstrument(InstrumentChoice(kept.copy(label = "Main", confirmedByUser = true)))
        assertNull("a later rebuild keeps the merge", repository.state.value.ledger.instrument(gone.id))
        assertEquals("Main", repository.state.value.ledger.instrument(kept.id)!!.label)
    }

    @Test
    fun `a restored ledger takes a decision at once, and keeps it after a restart`() = runTest {
        repository().apply { loadPersona("freelancer", withStatements = false) }
        store.keepPersonaAsStored()
        val restarted = repository()
        runCurrent()
        assertTrue(restarted.state.value.restored)
        val target = transferAccount(restarted.state.value)
        val card = restarted.state.value.ledger.instruments.first { it.type == InstrumentType.CREDIT_CARD }

        restarted.decideInstrument(InstrumentChoice(target, notMine = true))
        restarted.decideInstrument(InstrumentChoice(card.copy(label = "Daily card", confirmedByUser = true)))

        val state = restarted.state.value
        assertTrue(state.restored)
        assertNull(state.ledger.instrument(target.id))
        assertTrue(state.ledger.transactionsOn(target.id).isEmpty())
        assertEquals("Daily card", state.ledger.instrument(card.id)!!.label)
        assertEquals("stored, so the next restart shows it too", state.ledger.transactions, store.ledger.transactions)
        assertEquals(state.ledger.instruments, store.ledger.instruments)

        val again = repository()
        runCurrent()
        assertEquals(state.ledger.instruments, again.state.value.ledger.instruments)
        assertEquals(2, again.state.value.instrumentChoices.size)
    }

    /** A bank account that receives transfers from another of the user's accounts. */
    private fun transferAccount(state: PipelineState) = state.ledger.instruments.filter {
        it.type == InstrumentType.BANK_ACCOUNT
    }.maxBy { account ->
        state.ledger.transactionsOn(account.id).count { it.kind == TxnKind.INTERNAL_TRANSFER }
    }

    private fun spentInTheYear(state: PipelineState) =
        SpendEngine(state.ledger.snapshot).spent(DateRange(LocalDate(2026, 1, 1), LocalDate(2026, 12, 31))).total
}
