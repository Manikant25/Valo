package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.fixture.PersonaFixtureReader
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.MessageOrigin
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.data.statement.StatementRead
import com.manikant.valo.core.database.StoredLedger
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.core.model.fx.FxRateSource
import com.manikant.valo.core.model.fx.ReferenceRates
import com.manikant.valo.core.model.rawMessage
import com.manikant.valo.domain.ingest.review.ReviewReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class PipelineRepositoryTest {

    private val store = FakeLedgerStore()
    private val reader = FakeStatementReader()
    private val salaried by lazy { PersonaFixtureReader(TestFixtures.files, INDIA).read("salaried") }

    /** The salaried inbox's first messages, as an SMS inbox would hand them over. */
    private val inbox by lazy { salaried.messages.sortedBy { it.receivedAt }.take(INBOX_SIZE) }

    private fun TestScope.repository(vararg sources: FakeSource) = repository(sources.toList())

    private fun TestScope.repository(sources: List<FakeSource>, referenceRates: Flow<FxRateSource> = emptyFlow()) =
        DefaultPipelineRepository(
            regions = INDIA_PACKS,
            fixtureRegions = INDIA,
            homeCurrency = { Currency.INR },
            store = store,
            sources = sources,
            fixtureFiles = TestFixtures.files,
            statementReader = reader,
            scope = backgroundScope,
            workDispatcher = StandardTestDispatcher(testScheduler),
            referenceRates = referenceRates,
        )

    @Test
    fun `the packaged personas are listed`() = runTest {
        assertEquals(
            listOf("salaried", "freelancer", "student", "family", "traveller", "investor"),
            repository().personas,
        )
    }

    /**
     * #243 QA-41: the traveller, who spends euros and dollars on a rupee card, loads like the
     * others, and every foreign spend converts at the persona's own rates (the rates its truth was
     * billed at), with no downloaded rates on the phone.
     */
    @Test
    fun `the traveller loads, and every foreign spend converts at its own rates`() = runTest {
        val repository = repository()

        repository.loadPersona("traveller")

        val state = repository.state.value
        assertEquals("traveller", state.fixture!!.persona)
        assertEquals(state.fixture!!.messageCount, state.messages.size)
        assertEquals(state.fixture!!.statementCount, state.statements.size)
        assertFalse(state.statements.any { it.rejected })
        val ledger = state.ledger
        val foreign = ledger.transactions.filter { it.amount.currency != Currency.INR }
        assertEquals(setOf(Currency.EUR, Currency.USD), foreign.map { it.amount.currency }.toSet())
        val unconverted = foreign.filter {
            ledger.rates.rate(it.amount.currency, Currency.INR, it.occurredAt.toLocalDateTime(ledger.zone).date) == null
        }
        assertEquals(emptyList<Any>(), unconverted)
    }

    @Test
    fun `leaving the traveller for real capture drops its rates`() = runTest {
        val repository = repository()
        repository.loadPersona("traveller", withStatements = false)

        repository.clearAll()

        assertNull(repository.state.value.ledger.rates.rate(Currency.USD, Currency.INR, LocalDate(2026, 3, 2)))
    }

    @Test
    fun `a persona replays every message through the real pipeline and stores the ledger`() = runTest {
        val repository = repository()

        repository.loadPersona("salaried")

        val state = repository.state.value
        val truth = state.fixture!!
        assertEquals(truth.messageCount, state.messages.size)
        assertEquals(
            mapOf(
                MessageOutcome.ACCEPTED to 970,
                MessageOutcome.NEEDS_REVIEW to 70,
                MessageOutcome.DROPPED to 197,
                MessageOutcome.NOTICE to 56,
            ),
            state.messages.groupingBy { it.outcome }.eachCount(),
        )
        assertEquals(70, state.reviewQueue.size)
        assertTrue(state.messages.all { it.origin == MessageOrigin.FIXTURE })
        // 979 truth transactions; the rest are cash, UPI Lite and wallet spends nothing reported,
        // which the truth counts apart (#243 QA-69).
        assertEquals(979, truth.transactionCount)
        assertEquals(892, state.ledger.transactions.size)
        assertEquals(892, truth.reportedTransactions(withStatements = true))
        assertEquals(87, truth.unreportedTransactions(withStatements = true))
        assertEquals(24, state.ledger.cycles.size)
        assertEquals(48, state.statements.size)
        assertEquals(662, state.statements.sumOf { it.matched })
        assertEquals(66, state.statements.sumOf { it.added })
        assertFalse(state.statements.any { it.rejected })
        assertEquals(state.ledger.transactions.toSet(), store.ledger.transactions.toSet())
        assertEquals(state.ledger.sources.toSet(), store.ledger.sources.toSet())
        assertEquals(state.ledger.instruments, store.ledger.instruments)
        assertTrue("one rule per merchant", store.storedRules.isNotEmpty())
        assertNull(state.activity)
        // The assistant's tools name payees as the screens do, not by their printed handle.
        val names = state.ledger.payeeNames().values.toSet()
        assertTrue(names.toString(), "City Power Board" in names && "Citypowerboard" !in names)
    }

    @Test
    fun `without statements, what only a statement shows is missing`() = runTest {
        val repository = repository()

        repository.loadPersona("salaried", withStatements = false)

        val state = repository.state.value
        assertEquals(826, state.ledger.transactions.size)
        // Messages reported 884; the rest wait in the review queue, which the statements filled in.
        assertEquals(884, state.fixture!!.reportedTransactions(withStatements = false))
        assertTrue(state.statements.isEmpty())
        assertTrue(state.owedAnchors.isEmpty())
    }

    @Test
    fun `a persona replaces the ledger only, never everything (QA-43)`() = runTest {
        val repository = repository()

        repository.loadPersona("student", withStatements = false)

        assertEquals(1, store.ledgerClears)
        assertEquals(0, store.clears)
    }

    @Test
    fun `a new load replaces the last one`() = runTest {
        val repository = repository()
        repository.loadPersona("salaried")

        repository.loadPersona("student", withStatements = false)

        val state = repository.state.value
        assertEquals("student", state.fixture!!.persona)
        assertEquals(state.fixture!!.messageCount, state.messages.size)
        assertTrue(state.messages.all { it.message.id.startsWith("stu-") })
    }

    @Test
    fun `backfill reads the inbox newest first up to the limit and builds the ledger`() = runTest {
        val sms = FakeSource(SourceType.SMS, history = inbox)
        val notifications = FakeSource(SourceType.NOTIFICATION)
        val repository = repository(sms, notifications)

        val read = repository.backfill(SourceType.SMS, limit = 10)

        assertEquals(10, read)
        assertEquals(1, sms.backfillCalls)
        assertEquals(0, notifications.backfillCalls)
        val state = repository.state.value
        // Newest first: the ten latest of the inbox.
        assertEquals(inbox.takeLast(10).map { it.id }.reversed(), state.messages.map { it.message.id })
        assertTrue(state.messages.all { it.origin == MessageOrigin.BACKFILL })
        assertTrue(state.ledger.transactions.isNotEmpty())
        assertEquals(store.ledger.transactions, state.ledger.transactions)
        assertNull(state.fixture)
    }

    @Test
    fun `a message seen live and again in the inbox is one transaction`() = runTest {
        val sms = FakeSource(SourceType.SMS, history = inbox)
        val repository = repository(sms)
        runCurrent()
        val accepted = inbox.first { it.id == "sal-m00001" }

        sms.liveFeed.emit(accepted)
        runCurrent()
        val afterLive = repository.state.value.ledger.transactions.size
        repository.backfill(SourceType.SMS)

        val traces = repository.state.value.messages.filter { it.message.id == accepted.id }
        assertEquals(listOf(MessageOutcome.DUPLICATE, MessageOutcome.ACCEPTED), traces.map { it.outcome })
        assertEquals(listOf(MessageOrigin.BACKFILL, MessageOrigin.LIVE), traces.map { it.origin })
        assertEquals(1, afterLive)
        val transaction = repository.state.value.ledger.transactionForSource(accepted.id)!!
        assertEquals(1, repository.state.value.ledger.sourcesOf(transaction.id).count { it.rawRef == accepted.id })
    }

    @Test
    fun `live messages stay out of a loaded persona`() = runTest {
        val notifications = FakeSource(SourceType.NOTIFICATION)
        val repository = repository(notifications)
        repository.loadPersona("student", withStatements = false)
        val before = repository.state.value.messages.size

        notifications.liveFeed.emit(inbox.first())
        runCurrent()

        assertEquals(before, repository.state.value.messages.size)
        assertEquals(1, repository.state.value.liveSkipped)
    }

    @Test
    fun `confirming a review item puts it in the ledger and teaches a learned template`() = runTest {
        val repository = repository(FakeSource(SourceType.SMS, history = inbox))
        repository.backfill(SourceType.SMS)
        val item = repository.state.value.reviewQueue.first { it.id == ATM_WITHDRAWAL }
        assertEquals(setOf(ReviewReason.NO_PARSER), item.reasons)

        repository.confirm(item.id, atmWithdrawalAsTheUserReadsIt())

        val state = repository.state.value
        assertTrue(state.reviewQueue.none { it.id == ATM_WITHDRAWAL })
        val trace = state.message(ATM_WITHDRAWAL)!!
        assertEquals(MessageOutcome.CONFIRMED, trace.outcome)
        assertEquals(ParsedBy.USER, trace.extraction!!.parsedBy)
        val transaction = state.ledger.transactionForSource(ATM_WITHDRAWAL)!!
        assertEquals(Money(ATM_AMOUNT, Currency.INR), transaction.amount)
        assertEquals(1, store.templates.size)
        assertEquals("ZENBNK", store.templates.values.single().senderHeader)
    }

    @Test
    fun `a known format from an unexpected sender waits, and trusting the sender stores a learned template`() =
        runTest {
            val real = inbox.first { it.id == IMPS_DEBIT }
            val spoofed = rawMessage(SourceType.SMS, "ZENBNK", real.body, real.receivedAt)
            val repository = repository(FakeSource(SourceType.SMS, history = listOf(spoofed)))
            repository.backfill(SourceType.SMS)
            val item = repository.state.value.reviewQueue.single()
            assertEquals(setOf(ReviewReason.UNEXPECTED_SENDER), item.reasons)
            assertNull(repository.state.value.ledger.transactionForSource(spoofed.id))

            repository.confirm(item.id, rememberSender = true)

            assertEquals(MessageOutcome.CONFIRMED, repository.state.value.message(spoofed.id)!!.outcome)
            assertEquals("zenbnk", store.templates.values.single().senderHeader)
        }

    @Test
    fun `without statements, a transfer's credit pairs with the IMPS debit the template reads after it`() = runTest {
        val repository = repository()

        repository.loadPersona("salaried", withStatements = false)

        val state = repository.state.value
        assertEquals(MessageOutcome.ACCEPTED, state.message(IMPS_DEBIT)!!.outcome)
        assertEquals(ParsedBy.TEMPLATE, state.message(IMPS_DEBIT)!!.extraction!!.parsedBy)
        val ledger = state.ledger
        val debit = ledger.transactionForSource(IMPS_DEBIT)!!
        val credit = ledger.transactionForSource(IMPS_CREDIT)!!
        assertEquals(Money(IMPS_AMOUNT, Currency.INR), debit.amount)
        assertEquals(TxnKind.INTERNAL_TRANSFER, debit.kind)
        assertEquals(TxnKind.INTERNAL_TRANSFER, credit.kind)
        assertEquals(listOf(TxnLink(debit.id, credit.id, LinkType.TRANSFER_PAIR)), ledger.linksOf(credit.id))
        assertEquals(TxnKind.INTERNAL_TRANSFER, ledger.transactionForSource(NEXT_IMPS_CREDIT)!!.kind)
    }

    @Test
    fun `a dismissed item leaves the queue and the ledger alone`() = runTest {
        val repository = repository(FakeSource(SourceType.SMS, history = inbox))
        repository.backfill(SourceType.SMS)
        val transactions = repository.state.value.ledger.transactions

        repository.dismiss(ATM_WITHDRAWAL)

        val state = repository.state.value
        assertEquals(MessageOutcome.DISMISSED, state.message(ATM_WITHDRAWAL)!!.outcome)
        assertTrue(state.reviewQueue.none { it.id == ATM_WITHDRAWAL })
        assertEquals(transactions, state.ledger.transactions)
    }

    @Test
    fun `an imported statement joins the ledger and its password is wiped`() = runTest {
        val repository = repository(FakeSource(SourceType.SMS, history = salaried.messages))
        repository.backfill(SourceType.SMS)
        val january = salaried.statements.first { it.name == "sal-zen-sav-2026-01" }
        reader.returns(january.statement)
        val password = "ddmm1990".toCharArray()

        val outcome = repository.importStatement(PDF, password, january.target)

        val imported = (outcome as StatementImportOutcome.Imported).statement
        assertEquals("ddmm1990", reader.passwordSeen)
        assertArrayEquals(CharArray(password.size), password)
        assertEquals(january.statement.lines.size, imported.lines)
        assertEquals(imported.lines, imported.matched + imported.added)
        assertTrue(imported.matched > 0)
        assertFalse(imported.rejected)
        assertEquals(listOf(imported), repository.state.value.statements)
    }

    @Test
    fun `a statement the reader rejects changes nothing`() = runTest {
        val repository = repository()
        reader.result = StatementRead.Failed(ImportProblem.WrongPassword)

        val outcome = repository.importStatement(
            PDF,
            "nope".toCharArray(),
            StatementTarget.ByNumber(InstrumentType.BANK_ACCOUNT, null),
        )

        assertEquals(StatementImportOutcome.Failed(ImportProblem.WrongPassword), outcome)
        assertTrue(repository.state.value.statements.isEmpty())
        assertNull(repository.state.value.activity)
    }

    @Test
    fun `clear all empties the database and the session`() = runTest {
        val repository = repository()
        repository.loadPersona("freelancer", withStatements = false)

        repository.clearAll()

        assertEquals(StoredLedger.EMPTY, store.ledger)
        assertTrue(store.storedRules.isEmpty())
        val state = repository.state.value
        assertTrue(state.messages.isEmpty() && state.ledger.transactions.isEmpty() && state.reviewQueue.isEmpty())
        assertNull(state.fixture)
    }

    @Test
    fun `after a restart the stored ledger is shown, and a live message doesn't overwrite it`() = runTest {
        repository().apply { loadPersona("freelancer", withStatements = false) }
        store.keepPersonaAsStored()
        val stored = store.ledger
        val notifications = FakeSource(SourceType.NOTIFICATION)

        val restarted = repository(notifications)
        runCurrent()

        assertTrue(restarted.state.value.restored)
        assertEquals(stored.transactions, restarted.state.value.ledger.transactions)
        assertTrue(restarted.state.value.messages.isEmpty())

        notifications.liveFeed.emit(inbox.first())
        runCurrent()
        assertEquals(1, restarted.state.value.messages.size)
        assertEquals(stored, store.ledger)
        assertTrue(restarted.state.value.restored)
    }

    @Test
    fun `a repository created before the database is unlocked still restores the stored ledger`() = runTest {
        // #90: the notification listener started the process, so no splash unlocked the database.
        repository().apply { loadPersona("freelancer", withStatements = false) }
        store.keepPersonaAsStored()
        val stored = store.ledger
        store.lock()

        val restarted = repository()
        runCurrent()
        assertEquals(ActivityKind.RESTORING, restarted.state.value.activity?.kind)
        assertTrue(restarted.state.value.ledger.transactions.isEmpty())

        store.unlock()
        runCurrent()

        assertNull(restarted.state.value.activity)
        assertTrue(restarted.state.value.restored)
        assertEquals(stored.transactions, restarted.state.value.ledger.transactions)
    }

    @Test
    fun `a database that can't be opened yet is retried, never shown or stored as empty`() = runTest {
        repository().apply { loadPersona("freelancer", withStatements = false) }
        store.keepPersonaAsStored()
        val stored = store.ledger
        val replaces = store.replaces
        store.lock()
        store.openFailures = 2
        store.unlock()
        val notifications = FakeSource(SourceType.NOTIFICATION)

        val restarted = repository(notifications)
        runCurrent()
        notifications.liveFeed.emit(inbox.first())
        runCurrent()
        assertEquals(ActivityKind.RESTORING, restarted.state.value.activity?.kind)
        assertTrue(restarted.state.value.ledger.transactions.isEmpty())

        advanceTimeBy(5.seconds)
        runCurrent()

        assertTrue(restarted.state.value.restored)
        assertEquals(stored.transactions, restarted.state.value.ledger.transactions)
        assertEquals(1, restarted.state.value.messages.size)
        assertEquals(replaces, store.replaces)
        assertEquals(stored, store.ledger)
    }

    @Test
    fun `a live message that arrives during the restore is kept and doesn't overwrite the stored ledger`() = runTest {
        repository().apply { loadPersona("freelancer", withStatements = false) }
        store.keepPersonaAsStored()
        val stored = store.ledger
        store.lock()
        val notifications = FakeSource(SourceType.NOTIFICATION)
        val restarted = repository(notifications)
        runCurrent()

        notifications.liveFeed.emit(inbox.first())
        runCurrent()
        assertEquals(ActivityKind.RESTORING, restarted.state.value.activity?.kind)
        assertTrue(restarted.state.value.messages.isEmpty())

        store.unlock()
        runCurrent()

        val state = restarted.state.value
        assertTrue(state.restored)
        assertEquals(stored.transactions, state.ledger.transactions)
        assertEquals(listOf(inbox.first().id), state.messages.map { it.message.id })
        assertEquals(MessageOrigin.LIVE, state.messages.single().origin)
        assertEquals(stored, store.ledger)
    }

    @Test
    fun `after a restart real capture catches up from the inbox and every live message updates the ledger`() = runTest {
        repository(FakeSource(SourceType.SMS, history = inbox.dropLast(1))).backfill(SourceType.SMS)
        val before = store.ledger.sources.map { it.rawRef }.toSet()
        val later = salaried.messages.sortedBy { it.receivedAt }.drop(INBOX_SIZE).take(LIVE_BATCH)
        val sms = FakeSource(SourceType.SMS, history = inbox)

        val restarted = repository(sms)
        runCurrent()

        // The message that came while the app wasn't running is read from the inbox.
        assertFalse(restarted.state.value.restored)
        assertTrue(store.ledger.sources.map { it.rawRef }.toSet().containsAll(before))
        assertEquals(inbox.size, restarted.state.value.messages.size)

        later.forEach { sms.liveFeed.emit(it) }
        runCurrent()
        val refs = store.ledger.sources.map { it.rawRef }.toSet()
        assertTrue("a live message reaches the stored ledger", later.any { it.id in refs })
        assertEquals(refs, restarted.state.value.ledger.sources.map { it.rawRef }.toSet())
    }

    @Test
    fun `a notification captured before a restart stays in the ledger, without its text`() = runTest {
        val notification = salaried.messages.first { it.sourceType == SourceType.NOTIFICATION }
        val notifications = FakeSource(SourceType.NOTIFICATION)
        val first = repository(FakeSource(SourceType.SMS, history = inbox), notifications)
        first.backfill(SourceType.SMS)
        notifications.liveFeed.emit(notification)
        runCurrent()
        assertTrue(store.ledger.sources.any { it.rawRef == notification.id })
        val kept = store.inputs.getValue(notification.id).body
        assertFalse(kept, kept.contains(notification.body))

        // With the SMS inbox, and without it (a Play build has notifications only).
        for (sources in listOf(listOf(FakeSource(SourceType.SMS, history = inbox)), emptyList())) {
            val restarted = repository(*(sources + FakeSource(SourceType.NOTIFICATION)).toTypedArray())
            runCurrent()
            assertFalse(restarted.state.value.restored)
            assertTrue(restarted.state.value.ledger.sources.any { it.rawRef == notification.id })
        }
    }

    @Test
    fun `a confirmed quick-add is cash in the ledger, teaches nothing, and stays after a restart`() = runTest {
        val first = repository()
        runCurrent()
        val message =
            rawMessage(SourceType.QUICK_ADD, "user", "Gave 500 to Raju for milk", Instant.parse("2026-03-10T04:30:00Z"))
        val draft = ExtractedTransaction(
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
        )
        first.addQuickAdd(message, draft)
        first.addQuickAdd(message, draft)
        runCurrent()

        val saved = first.state.value.ledger.transactions.filter { it.amount == Money.ofMajor(500, Currency.INR) }
        assertEquals("a double tap is one entry", 1, saved.size)
        assertEquals("i-cash", saved.single().instrumentId)
        assertTrue(store.learnedTemplates().isEmpty())
        assertTrue(message.id in store.inputs)

        val restarted = repository()
        runCurrent()
        assertTrue(restarted.state.value.ledger.sources.any { it.rawRef == message.id })
    }

    @Test
    fun `a spend abroad converts at the rate its card billed, and the rate stays after a restart`() = runTest {
        val alerts = listOf(
            "INR 2500.00 spent on Kestrel Bank Credit Card XX4417 at CORNER BOOKS on 2026-03-02:10:00:00. " +
                "Avl Lmt: INR 400000.00. Not you? Call 1800-555-0102",
            "Intl txn: USD 12.50 spent on Kestrel Bank Credit Card XX4417 at HARBOR CAFE*LISBON on " +
                "2026-03-03:11:00:00. Avl Lmt: INR 398950.00. Not you? Call 1800-555-0102",
        ).mapIndexed { day, text ->
            rawMessage(SourceType.SMS, "AX-KSTRBK-T", text, Instant.parse("2026-03-0${day + 2}T05:30:10Z"))
        }
        val first = repository(FakeSource(SourceType.SMS, history = alerts))
        first.backfill(SourceType.SMS)

        val spend = first.state.value.ledger.transactions.single { it.amount.currency == Currency.USD }
        val rate = first.state.value.ledger.billedRates.single()
        assertEquals(Money(105_000, Currency.INR), rate.convert(spend.amount))
        assertEquals(rate, first.state.value.ledger.rates.rate(Currency.USD, Currency.INR, LocalDate(2026, 3, 3)))
        assertEquals(listOf(rate), store.ledger.billedRates)

        val restarted = repository()
        runCurrent()
        assertEquals(listOf(rate), restarted.state.value.ledger.billedRates)
    }

    @Test
    fun `a spend abroad with no billed rate converts at the downloaded rate, and a new download updates it`() =
        runTest {
            val alert = rawMessage(
                SourceType.SMS,
                "AX-KSTRBK-T",
                "Intl txn: USD 12.50 spent on Kestrel Bank Credit Card XX4417 at HARBOR CAFE*LISBON on " +
                    "2026-03-06:11:00:00. Avl Lmt: INR 398950.00. Not you? Call 1800-555-0102",
                Instant.parse("2026-03-06T05:30:10Z"),
            )
            val day = LocalDate(2026, 3, 6)
            fun reference(inr: String) = ReferenceRates(
                listOf(
                    FxRate.parse(Currency.EUR, Currency.USD, day, "1.25"),
                    FxRate.parse(Currency.EUR, Currency.INR, day, inr),
                ),
            )
            val downloads = MutableStateFlow<FxRateSource>(reference("105"))
            val repository = repository(listOf(FakeSource(SourceType.SMS, history = listOf(alert))), downloads)
            repository.backfill(SourceType.SMS)

            val spend = repository.state.value.ledger.transactions.single()
            assertTrue(repository.state.value.ledger.billedRates.isEmpty())
            assertEquals(
                Money(105_000, Currency.INR),
                repository.state.value.ledger.rates.rate(Currency.USD, Currency.INR, day)?.convert(spend.amount),
            )

            downloads.value = reference("106.25")
            runCurrent()
            assertEquals(
                Money(106_250, Currency.INR),
                repository.state.value.ledger.rates.rate(Currency.USD, Currency.INR, day)?.convert(spend.amount),
            )
        }

    @Test
    fun `an imported statement stays in the ledger after a restart`() = runTest {
        repository(FakeSource(SourceType.SMS, history = salaried.messages)).backfill(SourceType.SMS)
        val january = salaried.statements.first { it.name == "sal-zen-sav-2026-01" }
        reader.returns(january.statement)
        val first = repository(FakeSource(SourceType.SMS, history = salaried.messages))
        runCurrent()
        val imported = (first.importStatement(PDF, null, january.target) as StatementImportOutcome.Imported).statement

        val restarted = repository(FakeSource(SourceType.SMS, history = salaried.messages))
        runCurrent()

        assertEquals(listOf(imported), restarted.state.value.statements)
    }

    @Test
    fun `capture sources report their access and permissions`() = runTest {
        val sms = FakeSource(SourceType.SMS, requiredPermissions = listOf("p.READ", "p.RECEIVE"))
        val repository = repository(sms, FakeSource(SourceType.NOTIFICATION))

        val statuses = repository.captureSources()

        assertEquals(listOf(SourceType.SMS, SourceType.NOTIFICATION), statuses.map { it.sourceType })
        assertEquals(listOf("p.READ", "p.RECEIVE"), statuses.first().requiredPermissions)
        assertTrue(statuses.all { it.hasAccess })
    }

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
        const val INBOX_SIZE = 40
        const val LIVE_BATCH = 5
        const val IMPS_DEBIT = "sal-m00002"
        const val IMPS_CREDIT = "sal-m00001"
        const val NEXT_IMPS_CREDIT = "sal-m00096"
        val PDF = PickedFile("content://statements/1", "statement.pdf", isPdf = true)
        const val IMPS_AMOUNT = 3_500_000L
        const val ATM_WITHDRAWAL = "sal-m00039"
        const val ATM_AMOUNT = 100_000L
    }
}
