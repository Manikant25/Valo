package com.manikant.valo.core.data

import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.domain.ledger.merchant.MerchantTags
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Activity's tags (#259): the user tags a payee "Gym" (or a v1 category), and every payment to it
 * gets that category, in a rebuilt ledger and in one restored after a restart. Synthetic personas.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MerchantTagsRepositoryTest {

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

    /** A taggable payment whose payee has several payments, so the tag must reach all of them. */
    private fun PipelineState.repeatedPayee(): Transaction = ledger.transactions
        .filter { MerchantTags.taggable(it) && it.merchantId != null }
        .groupBy { it.merchantId }
        .maxBy { (_, payments) -> payments.size }
        .value.first()

    private fun PipelineState.paymentsTo(merchantId: String?) =
        ledger.transactions.filter { it.merchantId == merchantId && MerchantTags.taggable(it) }

    @Test
    fun `a tag gives every payment to the payee the category, and a later rebuild keeps it`() = runTest {
        val repository = repository().apply { loadPersona("salaried") }
        val txn = repository.state.value.repeatedPayee()
        assertTrue(repository.state.value.paymentsTo(txn.merchantId).size > 1)

        repository.tagMerchant(txn.id, "gym")

        val tagged = repository.state.value.paymentsTo(txn.merchantId)
        assertTrue(tagged.isNotEmpty())
        assertTrue(tagged.all { it.categoryId == "gym" })
        assertEquals(listOf("tag-${txn.merchantId}"), store.rules().filter { it.id.startsWith("tag-") }.map { it.id })

        // Re-tagging the same payee replaces the tag; another rebuild keeps it.
        repository.tagMerchant(txn.id, "groceries")
        assertTrue(repository.state.value.paymentsTo(txn.merchantId).all { it.categoryId == "groceries" })
        assertEquals(1, store.rules().count { it.id.startsWith("tag-") })
    }

    @Test
    fun `a restored ledger takes a tag at once, stores it, and keeps it after a restart`() = runTest {
        repository().apply { loadPersona("freelancer", withStatements = false) }
        store.keepPersonaAsStored()
        val restarted = repository()
        runCurrent()
        assertTrue(restarted.state.value.restored)
        val txn = restarted.state.value.repeatedPayee()

        restarted.tagMerchant(txn.id, "vegetable_seller")

        val state = restarted.state.value
        assertTrue(state.restored)
        assertTrue(state.paymentsTo(txn.merchantId).all { it.categoryId == "vegetable_seller" })
        assertEquals("stored, so the next restart shows it too", state.ledger.transactions, store.ledger.transactions)

        val again = repository()
        runCurrent()
        assertTrue(again.state.value.paymentsTo(txn.merchantId).all { it.categoryId == "vegetable_seller" })
    }

    @Test
    fun `income and transfers can't be tagged, and nothing changes`() = runTest {
        val repository = repository().apply { loadPersona("salaried") }
        val income = repository.state.value.ledger.transactions.first { !MerchantTags.taggable(it) }
        val before = repository.state.value.ledger.transactions

        repository.tagMerchant(income.id, "gym")

        assertEquals(before, repository.state.value.ledger.transactions)
        assertTrue(store.rules().none { it.id.startsWith("tag-") })
    }

    @Test
    fun `taking a tag away clears it from every payment to the payee, in a rebuilt and a restored ledger`() = runTest {
        val built = repository().apply { loadPersona("freelancer", withStatements = false) }
        val txn = built.state.value.repeatedPayee()
        built.tagMerchant(txn.id, "gym")
        built.tagMerchant(txn.id, null)
        assertTrue(built.state.value.paymentsTo(txn.merchantId).none { it.categoryId == "gym" })
        assertEquals(1, store.rules().count { it.id.startsWith("tag-") })

        built.tagMerchant(txn.id, "gym")
        store.keepPersonaAsStored()
        val restarted = repository()
        runCurrent()
        assertTrue(restarted.state.value.paymentsTo(txn.merchantId).all { it.categoryId == "gym" })
        restarted.tagMerchant(txn.id, null)
        assertTrue(restarted.state.value.paymentsTo(txn.merchantId).none { it.categoryId == "gym" })
        assertEquals("stored", restarted.state.value.ledger.transactions, store.ledger.transactions)
    }
}
