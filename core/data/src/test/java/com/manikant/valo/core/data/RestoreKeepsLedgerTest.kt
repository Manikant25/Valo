package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.fixture.PersonaFixtureReader
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.PipelineGate
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.database.StoredLedger
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #191: a ledger restored onto another phone survives the rebuild from that phone's SMS inbox,
 * which holds only some of the messages it was built from. Synthetic data only (the generator's
 * salaried persona).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RestoreKeepsLedgerTest {

    private val oldPhone = FakeLedgerStore()
    private val newPhone = FakeLedgerStore()
    private val reader = FakeStatementReader()
    private val salaried by lazy { PersonaFixtureReader(TestFixtures.files, INDIA).read("salaried") }
    private val sms by lazy {
        salaried.messages.filter { it.sourceType == SourceType.SMS }.sortedBy { it.receivedAt }
    }
    private val oldInbox by lazy { sms.take(OLD_INBOX) }

    /** The new phone's inbox: the oldest messages and the reviewed one are gone, newer ones came. */
    private val newInbox by lazy {
        sms.take(OLD_INBOX).drop(GONE).filterNot { it.id == ATM_WITHDRAWAL } + sms.drop(OLD_INBOX).take(NEW)
    }

    private fun TestScope.repository(
        store: FakeLedgerStore,
        vararg sources: FakeSource,
        gate: PipelineGate = PipelineGate(),
    ) = DefaultPipelineRepository(
        regions = INDIA_PACKS,
        fixtureRegions = INDIA,
        homeCurrency = { Currency.INR },
        store = store,
        sources = sources.toList(),
        fixtureFiles = TestFixtures.files,
        statementReader = reader,
        scope = backgroundScope,
        workDispatcher = StandardTestDispatcher(testScheduler),
        gate = gate,
    )

    /**
     * The old phone's ledger, from every channel: SMS read from the inbox, notifications captured
     * live, a statement imported, a review item the user confirmed, an account they labelled.
     */
    private suspend fun TestScope.buildOldPhone(): StoredLedger {
        val notifications = FakeSource(SourceType.NOTIFICATION)
        val repository = repository(oldPhone, FakeSource(SourceType.SMS, history = oldInbox), notifications)
        repository.backfill(SourceType.SMS)
        val lastOld = oldInbox.last().receivedAt
        salaried.messages.filter { it.sourceType == SourceType.NOTIFICATION && it.receivedAt <= lastOld }
            .forEach { notifications.liveFeed.emit(it) }
        runCurrent()
        val january = salaried.statements.first { it.name == STATEMENT }
        reader.returns(january.statement)
        assertTrue(repository.importStatement(PDF, null, january.target) is StatementImportOutcome.Imported)
        repository.confirm(ATM_WITHDRAWAL, atmWithdrawalAsTheUserReadsIt())
        val account = repository.state.value.ledger.instruments.first { it.type == InstrumentType.BANK_ACCOUNT }
        repository.decideInstrument(InstrumentChoice(account.copy(label = LABEL, confirmedByUser = true)))

        val ledger = oldPhone.ledger
        val channels = ledger.sources.map { it.sourceType }.toSet()
        assertEquals(setOf(SourceType.SMS, SourceType.NOTIFICATION, SourceType.STATEMENT), channels)
        assertTrue(ledger.sources.any { it.rawRef == ATM_WITHDRAWAL && it.parsedBy == ParsedBy.USER })
        return ledger
    }

    @Test
    fun `a restored ledger rebuilt from a partial inbox loses nothing and doubles nothing`() = runTest {
        val restored = buildOldPhone()
        newPhone.restoreFrom(oldPhone)
        val gone = oldInbox.take(GONE).map { it.id } + ATM_WITHDRAWAL
        assertTrue("some restored rows come from messages this phone lacks", gone.any { restored.hasSource(it) })

        val restarted = repository(newPhone, FakeSource(SourceType.SMS, history = newInbox))
        runCurrent()

        assertFalse(restarted.state.value.restored)
        val rebuilt = newPhone.ledger
        assertEquals(rebuilt.transactions, restarted.state.value.ledger.transactions)
        assertKeeps(restored, rebuilt, newMessages = sms.drop(OLD_INBOX).take(NEW))
        // What the user did on the old phone holds.
        assertEquals(
            Money(ATM_AMOUNT, Currency.INR),
            restarted.state.value.ledger.transactionForSource(ATM_WITHDRAWAL)?.amount,
        )
        assertTrue(rebuilt.instruments.any { it.label == LABEL && it.confirmedByUser })
        assertEquals(listOf(PDF.name), restarted.state.value.statements.map { it.name })
    }

    @Test
    fun `restored rows stay through every later rebuild and the next restart`() = runTest {
        val restored = buildOldPhone()
        newPhone.restoreFrom(oldPhone)
        val sources = FakeSource(SourceType.SMS, history = newInbox)
        repository(newPhone, sources)
        runCurrent()

        // A live message rebuilds the ledger again.
        val live = sms.drop(OLD_INBOX + NEW).take(LIVE)
        live.forEach { sources.liveFeed.emit(it) }
        runCurrent()
        assertKeeps(restored, newPhone.ledger, newMessages = sms.drop(OLD_INBOX).take(NEW + LIVE))
        val afterLive = newPhone.ledger

        // The next process starts from that ledger, with the same inbox.
        val restarted = repository(newPhone, FakeSource(SourceType.SMS, history = newInbox + live))
        runCurrent()
        assertEquals(afterLive.transactions.toSet(), newPhone.ledger.transactions.toSet())
        assertEquals(afterLive.sources.toSet(), restarted.state.value.ledger.sources.toSet())
    }

    @Test
    fun `restored onto a phone without SMS access, the rebuild from stored inputs keeps the SMS rows`() = runTest {
        val restored = buildOldPhone()
        newPhone.restoreFrom(oldPhone)

        val restarted = repository(newPhone, FakeSource(SourceType.NOTIFICATION))
        runCurrent()

        assertFalse("the stored notifications and statement were rebuilt", restarted.state.value.restored)
        assertKeeps(restored, newPhone.ledger, newMessages = emptyList())
        assertEquals(restored.transactions.size, newPhone.ledger.transactions.size)
    }

    @Test
    fun `nothing the old session does writes over a restored ledger before the restart`() = runTest {
        val gate = PipelineGate()
        val inbox = FakeSource(SourceType.SMS, history = oldInbox)
        val running = repository(newPhone, inbox, gate = gate)
        running.backfill(SourceType.SMS)
        buildOldPhone()

        // The restore: the gate closes, then the tables are replaced underneath the running pipeline.
        gate.pause()
        newPhone.restoreFrom(oldPhone)
        val restored = newPhone.ledger
        val replaces = newPhone.replaces

        inbox.liveFeed.emit(sms[OLD_INBOX])
        backgroundScope.launch { running.dismiss(running.state.value.reviewQueue.first().id) }
        backgroundScope.launch { running.backfill(SourceType.SMS) }
        runCurrent()

        assertEquals(replaces, newPhone.replaces)
        assertEquals(restored, newPhone.ledger)

        // The restart: a new process, with its own gate, reads the restored ledger.
        val restarted = repository(newPhone, FakeSource(SourceType.NOTIFICATION))
        runCurrent()
        assertTrue(restarted.state.value.ledger.instruments.any { it.label == LABEL })
        assertKeeps(restored, newPhone.ledger, newMessages = emptyList())
    }

    /**
     * Every restored row is still there, once: by its id, or as the fresh transaction that shares
     * its message. What else is there came from [newMessages], and the totals add up.
     */
    private fun assertKeeps(restored: StoredLedger, rebuilt: StoredLedger, newMessages: List<RawMessage>) {
        val refs = rebuilt.sources.groupBy { it.rawRef }
        assertTrue("one transaction per message", refs.values.all { it.size == 1 })
        val lost = restored.sources.map { it.rawRef }.filter { it !in refs }
        assertTrue("restored sources lost: $lost", lost.isEmpty())

        val restoredRefs = restored.sources.map { it.rawRef }.toSet()
        val restoredIds = restored.transactions.map { it.id }.toSet()
        val added = rebuilt.transactions.filter { txn ->
            txn.id !in restoredIds && rebuilt.sourcesOf(txn.id).none { it in restoredRefs }
        }
        val newIds = newMessages.map { it.id }.toSet()
        assertTrue(added.all { txn -> rebuilt.sourcesOf(txn.id).all { it in newIds } })
        if (newMessages.isNotEmpty()) assertTrue("new messages reach the ledger", added.isNotEmpty())
        assertEquals(restored.transactions.size + added.size, rebuilt.transactions.size)
        for (direction in Direction.entries) {
            assertEquals(
                "$direction total",
                restored.transactions.total(direction) + added.total(direction),
                rebuilt.transactions.total(direction),
            )
        }
    }

    private fun StoredLedger.hasSource(ref: String) = sources.any { it.rawRef == ref }

    private fun StoredLedger.sourcesOf(txnId: String) = sources.filter { it.transactionId == txnId }.map { it.rawRef }

    private fun List<Transaction>.total(direction: Direction) =
        filter { it.direction == direction }.sumOf { it.amount.minor }

    /** The ATM withdrawal as the user would type it in: no built-in template reads this format. */
    private fun atmWithdrawalAsTheUserReadsIt() = ExtractedTransaction(
        rawMessageId = ATM_WITHDRAWAL,
        kind = TxnKind.ATM_WITHDRAWAL,
        amount = Money(ATM_AMOUNT, Currency.INR),
        direction = Direction.DEBIT,
        accountLast4 = "8744",
        merchant = "ZENO ATM BLR",
        refNo = "555713",
        balance = Money(2_917_356L, Currency.INR),
        date = LocalDate(2026, 1, 14),
        parsedBy = ParsedBy.USER,
        confidence = 1f,
    )

    private companion object {
        const val OLD_INBOX = 60
        const val GONE = 15
        const val NEW = 20
        const val LIVE = 5
        const val ATM_WITHDRAWAL = "sal-m00039"
        const val ATM_AMOUNT = 100_000L
        const val STATEMENT = "sal-zen-sav-2026-01"
        const val LABEL = "Everyday account"
        val PDF = PickedFile("content://statements/1", "statement.pdf", isPdf = true)
    }
}
