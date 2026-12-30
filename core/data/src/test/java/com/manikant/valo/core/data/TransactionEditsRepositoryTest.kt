package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.TransactionEdit.Hidden
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.rawMessage
import com.manikant.valo.domain.ledger.merchant.MerchantTags
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/**
 * Editing transactions (#259, owner decision): a captured one takes a payee, a note and a kind, and
 * is excluded rather than deleted; one added by hand also takes an amount and a date, and can be
 * deleted. Edits survive rebuilds and restarts. Synthetic personas and made-up entries.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TransactionEditsRepositoryTest {

    private val store = FakeLedgerStore()

    private fun TestScope.repository() = DefaultPipelineRepository(
        store = store,
        sources = emptyList(),
        fixtureFiles = TestFixtures.files,
        statementReader = FakeStatementReader(),
        scope = backgroundScope,
        workDispatcher = StandardTestDispatcher(testScheduler),
        regions = INDIA_PACKS,
        homeCurrency = { Currency.INR },
        fixtureRegions = INDIA,
    )

    private fun DefaultPipelineRepository.purchase() =
        state.value.ledger.transactions.first { it.kind == TxnKind.PURCHASE && MerchantTags.taggable(it) }

    @Test
    fun `a captured transaction takes a payee, a note and a kind, but keeps the bank's amount and date`() = runTest {
        val repository = repository().apply { loadPersona("salaried") }
        val txn = repository.purchase()

        repository.editTransaction(
            TransactionEdit(
                txn.id,
                payee = "Corner shop",
                note = "for the party",
                kind = TxnKind.INTERNAL_TRANSFER,
                amount = Money.ofMajor(1, txn.amount.currency),
                occurredAt = Instant.parse("2020-01-01T00:00:00Z"),
            ),
        )

        val ledger = repository.state.value.ledger
        val shown = ledger.transaction(txn.id)!!
        assertEquals("Corner shop", ledger.merchantNames[txn.id])
        assertEquals("for the party", shown.note)
        assertEquals(TxnKind.INTERNAL_TRANSFER, shown.kind)
        assertNull("a transfer between own accounts has no category", shown.categoryId)
        assertEquals("the bank's amount", txn.amount, shown.amount)
        assertEquals("the bank's date", txn.occurredAt, shown.occurredAt)
        assertNull(store.edits.getValue(txn.id).amount)

        // Another rebuild (a tag elsewhere) keeps the edit.
        val other = ledger.transactions.first {
            it.id != txn.id && MerchantTags.taggable(it) &&
                it.merchantId != txn.merchantId
        }
        repository.tagMerchant(other.id, "gym")
        assertEquals("for the party", repository.state.value.ledger.transaction(txn.id)!!.note)
    }

    @Test
    fun `deleting a captured transaction excludes it, it can be restored, and both survive a restart`() = runTest {
        repository().apply { loadPersona("freelancer", withStatements = false) }
        store.keepPersonaAsStored()
        val restarted = repository()
        runCurrent()
        val txn = restarted.purchase()

        restarted.editTransaction(TransactionEdit(txn.id, hidden = Hidden.DELETED))

        assertNull(restarted.state.value.ledger.transaction(txn.id))
        assertEquals(listOf(txn.id), restarted.state.value.excludedTransactions.map { it.id })
        assertEquals(Hidden.EXCLUDED, store.edits.getValue(txn.id).hidden)
        assertTrue("the stored ledger keeps it", store.ledger.transactions.any { it.id == txn.id })

        val again = repository()
        runCurrent()
        assertNull(again.state.value.ledger.transaction(txn.id))
        assertEquals(listOf(txn.id), again.state.value.excludedTransactions.map { it.id })

        again.editTransaction(TransactionEdit(txn.id))
        assertNotNull(again.state.value.ledger.transaction(txn.id))
        assertTrue(again.state.value.excludedTransactions.isEmpty())
        assertTrue(store.edits.isEmpty())
    }

    @Test
    fun `a quick-add takes a new amount and date, and deleting it removes it for good`() = runTest {
        val repository = repository()
        runCurrent()
        val message =
            rawMessage(SourceType.QUICK_ADD, "user", "Gave 500 to Raju for milk", Instant.parse("2026-03-10T04:30:00Z"))
        repository.addQuickAdd(
            message,
            ExtractedTransaction(
                rawMessageId = message.id,
                kind = TxnKind.PURCHASE,
                amount = Money.ofMajor(500, Currency.INR),
                direction = Direction.DEBIT,
                accountLast4 = null,
                merchant = "Raju",
                refNo = null,
                balance = null,
                date = LocalDate(2026, 3, 10),
                parsedBy = ParsedBy.USER,
                confidence = 1f,
            ),
        )
        runCurrent()
        val txn = repository.state.value.ledger.transactions.single()
        val moved = Instant.parse("2026-03-08T06:00:00Z")

        repository.editTransaction(
            TransactionEdit(txn.id, amount = Money.ofMajor(450, Currency.INR), occurredAt = moved),
        )

        val shown = repository.state.value.ledger.transaction(txn.id)!!
        assertEquals(Money.ofMajor(450, Currency.INR), shown.amount)
        assertEquals(moved, shown.occurredAt)

        repository.editTransaction(TransactionEdit(txn.id, hidden = Hidden.DELETED))
        assertNull(repository.state.value.ledger.transaction(txn.id))
        assertTrue("a deleted entry isn't offered for restore", repository.state.value.excludedTransactions.isEmpty())

        val restarted = repository()
        runCurrent()
        assertNull(restarted.state.value.ledger.transaction(txn.id))
    }

    @Test
    fun `a captured amount and date the user corrects are shown, kept after a restart, and can be undone`() = runTest {
        repository().apply { loadPersona("freelancer", withStatements = false) }
        store.keepPersonaAsStored()
        val restarted = repository()
        runCurrent()
        val txn = restarted.purchase()
        val right = Money(txn.amount.minor + 100, txn.amount.currency)
        val day = Instant.parse("2026-03-01T06:00:00Z")

        restarted.editTransaction(TransactionEdit(txn.id, amount = right, occurredAt = day, correction = true))

        val shown = restarted.state.value.ledger.transaction(txn.id)!!
        assertEquals(right, shown.amount)
        assertEquals(day, shown.occurredAt)
        val stored = store.ledger.transactions.single { it.id == txn.id }
        assertEquals("the stored ledger keeps the bank's reading", txn.amount, stored.amount)

        val again = repository()
        runCurrent()
        assertEquals(right, again.state.value.ledger.transaction(txn.id)!!.amount)

        again.editTransaction(TransactionEdit(txn.id))
        assertEquals(txn.amount, again.state.value.ledger.transaction(txn.id)!!.amount)
    }

    @Test
    fun `a rate the user sets converts that day's amounts, stays after a restart, and can be forgotten`() = runTest {
        val repository = repository()
        runCurrent()
        val at = Instant.parse("2026-03-10T09:00:00Z")
        val message = rawMessage(SourceType.QUICK_ADD, "user", "Paid 12 euros for lunch", at)
        repository.addQuickAdd(
            message,
            ExtractedTransaction(
                rawMessageId = message.id,
                kind = TxnKind.PURCHASE,
                amount = Money.ofMajor(12, Currency.EUR),
                direction = Direction.DEBIT,
                accountLast4 = null,
                merchant = "Cafe",
                refNo = null,
                balance = null,
                date = LocalDate(2026, 3, 10),
                parsedBy = ParsedBy.USER,
                confidence = 1f,
            ),
        )
        runCurrent()
        val day = LocalDate(2026, 3, 10)
        val euros = Money.ofMajor(12, Currency.EUR)
        assertNull("no rate yet", repository.state.value.ledger.snapshot.toHome(euros, day))

        val ninety = com.manikant.valo.core.model.fx.FxRate.parse(Currency.EUR, Currency.INR, day, "90")
        repository.setRate(Currency.EUR, Currency.INR, day, ninety)
        assertEquals(Money.ofMajor(1_080, Currency.INR), repository.state.value.ledger.snapshot.toHome(euros, day))

        val restarted = repository()
        runCurrent()
        assertEquals(Money.ofMajor(1_080, Currency.INR), restarted.state.value.ledger.snapshot.toHome(euros, day))

        restarted.setRate(Currency.EUR, Currency.INR, day, null)
        assertNull(restarted.state.value.ledger.snapshot.toHome(euros, day))
        assertTrue(store.manual.isEmpty())
    }
}
