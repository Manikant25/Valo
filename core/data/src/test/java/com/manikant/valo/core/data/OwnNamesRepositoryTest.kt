package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.fixture.PersonaFixtureReader
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.profile.OwnerNameSource
import com.manikant.valo.core.data.profile.OwnerNames
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.TxnKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #294: what the user says about a payee ("Is <name> you?", or re-kinding a payment into or out
 * of a transfer to their own account) is kept, and the real ledger is rebuilt with it, so every
 * payment to that payee follows. A generator persona's payees are never kept. Synthetic personas.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OwnNamesRepositoryTest {

    private val store = FakeLedgerStore()
    private val salaried by lazy { PersonaFixtureReader(TestFixtures.files, INDIA).read("salaried") }
    private val owners = FakeOwnerNames()

    private fun TestScope.repository(vararg sources: FakeSource) = DefaultPipelineRepository(
        regions = INDIA_PACKS,
        fixtureRegions = INDIA,
        homeCurrency = { Currency.INR },
        store = store,
        sources = sources.toList(),
        fixtureFiles = TestFixtures.files,
        statementReader = FakeStatementReader(),
        scope = backgroundScope,
        workDispatcher = StandardTestDispatcher(testScheduler),
        ownerNames = owners,
    )

    /** A payee the user paid more than once, as a spend. */
    private fun DefaultPipelineRepository.repeatedPayee(): String = state.value.ledger.transactions
        .filter { it.direction == Direction.DEBIT && it.kind == TxnKind.PURCHASE && it.counterparty != null }
        .groupingBy { it.counterparty!! }
        .eachCount()
        .filterValues { it > 1 }
        .keys
        .sorted()
        .first()

    private fun DefaultPipelineRepository.kindsOf(payee: String) =
        state.value.ledger.transactions.filter { it.counterparty == payee }.map { it.kind }.toSet()

    @Test
    fun `re-kinding a payment as a transfer to the user's own account teaches its payee, and back`() = runTest {
        val repository = repository(FakeSource(SourceType.SMS, history = salaried.messages))
        runCurrent()
        repository.backfill(SourceType.SMS)
        val payee = repository.repeatedPayee()
        val first = repository.state.value.ledger.transactions.first { it.counterparty == payee }

        repository.editTransaction(TransactionEdit(first.id, kind = TxnKind.INTERNAL_TRANSFER))
        runCurrent()

        assertEquals(setOf(payee), owners.names.value.confirmed)
        assertEquals("every payment to it follows", setOf(TxnKind.INTERNAL_TRANSFER), repository.kindsOf(payee))

        repository.editTransaction(TransactionEdit(first.id, kind = TxnKind.PURCHASE))
        runCurrent()

        assertEquals(setOf(payee), owners.names.value.refused)
        assertTrue(owners.names.value.confirmed.isEmpty())
        assertEquals(setOf(TxnKind.PURCHASE), repository.kindsOf(payee))
    }

    @Test
    fun `an answer about a persona's payee is not kept`() = runTest {
        val repository = repository().apply { loadPersona("salaried") }

        repository.decideOwnName(repository.repeatedPayee(), isOwn = true)

        assertEquals(OwnerNames.NONE, owners.names.value)
    }
}

/** [OwnerNameSource] in memory: answers land in [names] at once. */
private class FakeOwnerNames : OwnerNameSource {
    override val names = MutableStateFlow(OwnerNames.NONE)

    override suspend fun current() = names.value

    override suspend fun decide(payee: String, isOwn: Boolean) = names.update {
        if (isOwn) {
            it.copy(confirmed = it.confirmed + payee, refused = it.refused - payee)
        } else {
            it.copy(confirmed = it.confirmed - payee, refused = it.refused + payee)
        }
    }
}
