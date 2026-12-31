package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.home.DefaultHomeRepository
import com.manikant.valo.core.data.llm.ExtractionModel
import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.llm.FakeExtractionModel
import com.manikant.valo.core.data.llm.FakeLlmEngine
import com.manikant.valo.core.data.llm.FakeModelWorkScheduler
import com.manikant.valo.core.data.llm.LiteReason
import com.manikant.valo.core.data.llm.ModelAvailability
import com.manikant.valo.core.data.llm.ModelRunOutcome
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.core.data.llm.ModelWorkRequest
import com.manikant.valo.core.data.llm.TestPrompts
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.data.pipeline.MessageTrace
import com.manikant.valo.core.database.InMemoryModelAnswerStore
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.rawMessage
import com.manikant.valo.domain.ingest.review.ReviewReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Instant

/** The repository with the on-device model: templates at once, the model in the background, lite mode without it. */
@OptIn(ExperimentalCoroutinesApi::class)
class ModelExtractionRepositoryTest {

    private val store = FakeLedgerStore()
    private val answers = InMemoryModelAnswerStore()
    private val scheduler = FakeModelWorkScheduler()

    private fun sms(body: String, sender: String, time: String): RawMessage =
        rawMessage(SourceType.SMS, sender, body, Instant.parse("2026-03-20T$time+05:30"))

    /** A format the built-in templates read. */
    private val templated = sms(
        "Rs.292.00 debited from Zenora Bank A/c XX8744 on 20-03-26 to VPA tiffintrail.pay@zenora. " +
            "UPI Ref No 607913128383. Avl Bal Rs.46536.97. Not you? Call 1800-555-0101",
        "VM-ZENBNK-T",
        "08:00:00",
    )

    /** A format no template knows: the model reads it. */
    private fun netbanking(amount: String, ref: String, balance: String, time: String) = sms(
        "Rs.$amount paid from A/c XX9363 to ARJUN MEHTA via NetBanking on 20-Mar-26. Ref $ref. Avl Bal Rs.$balance",
        "AX-TIDEBK-T",
        time,
    )

    private val older = netbanking("35000.00", "600210721189", "61500.00", "09:00:00")
    private val newer = netbanking("1000.00", "600210721190", "60500.00", "10:00:00")
    private val inbox = listOf(templated, older, newer)

    /** Reads each message's amount right, except the newer one's: it invents 10000.00. */
    private fun reply(prompt: String): List<String> {
        val ref = Regex("""Ref (\d+)""").findAll(prompt).last().groupValues[1]
        val (amount, balance) = if (ref.endsWith("90")) "10000.00" to "60500.00" else "35000.00" to "61500.00"
        return listOf(
            """{"is_txn": true, "kind": "INTERNAL_TRANSFER", "amount": "$amount", "direction": "DEBIT", """ +
                """"account_last4": "9363", "merchant": "ARJUN MEHTA", "ref_no": "$ref", "balance": "$balance", """ +
                """"date": "20-Mar-26"}""",
        )
    }

    private fun TestScope.repository(
        model: ExtractionModel,
        vararg sources: FakeSource,
        clock: Clock? = null,
    ): DefaultPipelineRepository {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return DefaultPipelineRepository(
            regions = INDIA_PACKS,
            fixtureRegions = INDIA,
            homeCurrency = { Currency.INR },
            store = store,
            sources = sources.toList(),
            fixtureFiles = TestFixtures.files,
            statementReader = FakeStatementReader(),
            scope = backgroundScope,
            workDispatcher = dispatcher,
            model = ExtractionModelHost(model, { TestPrompts.s1 }, dispatcher),
            answers = answers,
            modelWorkScheduler = scheduler,
            clock = clock,
        )
    }

    private fun DefaultPipelineRepository.trace(message: RawMessage): MessageTrace =
        state.value.messages.last { it.message.id == message.id }

    @Test
    fun `templates read the inbox at once and the rest waits for the model's background work`() = runTest {
        val model = FakeExtractionModel(FakeLlmEngine(reply = ::reply))
        val repository = repository(model, FakeSource(SourceType.SMS, history = inbox))

        repository.backfill(SourceType.SMS)

        assertEquals(MessageOutcome.ACCEPTED, repository.trace(templated).outcome)
        assertEquals(setOf(ReviewReason.NO_PARSER), repository.trace(older).reviewReasons)
        assertEquals(2, repository.state.value.modelQueue.waiting)
        assertEquals(listOf(ModelWorkRequest(SourceType.SMS, null) to true), scheduler.scheduled)
        assertEquals("the model loads only when the work runs", 0, model.loads)
        assertEquals(ModelStatus.Unloaded, repository.modelStatus.value)
    }

    @Test
    fun `Home says how many messages are still being read while the model reads them (QA-33)`() = runTest {
        val repository =
            repository(FakeExtractionModel(FakeLlmEngine(reply = ::reply)), FakeSource(SourceType.SMS, history = inbox))
        val home =
            DefaultHomeRepository(repository, Clock.System, backgroundScope, StandardTestDispatcher(testScheduler))
        val shown = mutableListOf<Int>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { home.stillReading.collect { shown += it } }

        repository.backfill(SourceType.SMS)
        assertEquals("waiting for the background work, nothing is being read yet", listOf(0), shown)
        repository.runModelWork(ModelWorkRequest(SourceType.SMS))

        assertEquals("counts down while reading, then goes", listOf(0, 2, 1, 0), shown)
    }

    @Test
    fun `the model reads only the last few months - older messages wait for the user in review (QA-33)`() = runTest {
        val engine = FakeLlmEngine(reply = ::reply)
        val recent = rawMessage(
            SourceType.SMS,
            "AX-TIDEBK-T",
            "Rs.35000.00 paid from A/c XX9363 to ARJUN MEHTA via NetBanking on 20-Jun-26. Ref 600210721191. " +
                "Avl Bal Rs.61500.00",
            Instant.parse("2026-06-20T09:00:00+05:30"),
        )
        // The inbox's March messages are over three months old by then.
        val now = object : Clock {
            override fun now() = Instant.parse("2026-06-30T12:00:00Z")
        }
        val repository =
            repository(FakeExtractionModel(engine), FakeSource(SourceType.SMS, history = inbox + recent), clock = now)

        repository.backfill(SourceType.SMS)
        assertEquals("only the recent message waits for the model", 1, repository.state.value.modelQueue.waiting)
        assertEquals(ModelRunOutcome.Done, repository.runModelWork(ModelWorkRequest(SourceType.SMS)))

        val asked = engine.opened.flatMap { it.prompts }
        assertTrue("the recent one was asked about", asked.any { "600210721191" in it })
        assertFalse("the old ones weren't", asked.any { "600210721189" in it || "600210721190" in it })
        listOf(older, newer).forEach {
            assertEquals(MessageOutcome.NEEDS_REVIEW, repository.trace(it).outcome)
            assertEquals(setOf(ReviewReason.NO_PARSER), repository.trace(it).reviewReasons)
        }
        assertEquals(0, repository.state.value.modelQueue.waiting)
    }

    @Test
    fun `the model's readings are validated - a right one reaches the ledger, an invented amount goes to review`() =
        runTest {
            val engine = FakeLlmEngine(reply = ::reply)
            val repository = repository(FakeExtractionModel(engine), FakeSource(SourceType.SMS, history = inbox))
            repository.backfill(SourceType.SMS)

            assertEquals(ModelRunOutcome.Done, repository.runModelWork(ModelWorkRequest(SourceType.SMS)))

            val read = repository.trace(older)
            assertEquals(MessageOutcome.ACCEPTED, read.outcome)
            assertEquals(ParsedBy.LLM, read.extraction!!.parsedBy)
            val invented = repository.trace(newer)
            assertEquals(MessageOutcome.NEEDS_REVIEW, invented.outcome)
            assertEquals(setOf(ReviewReason.AMOUNT_NOT_IN_TEXT), invented.reviewReasons)

            // Newest first: the newer message was asked about first.
            assertTrue(engine.opened.first().prompts.first().contains("600210721190"))
            val state = repository.state.value
            assertEquals(2, state.ledger.transactions.size)
            assertEquals(store.ledger.transactions, state.ledger.transactions)
            assertEquals(0 to 2, state.modelQueue.waiting to state.modelQueue.modelTurns)
            assertFalse(state.modelQueue.running)
            assertEquals("the model is freed when the queue is done", 1, engine.unloads)
        }

    @Test
    fun `confirming the model's reading from review teaches a learned template`() = runTest {
        val repository = repository(
            FakeExtractionModel(FakeLlmEngine(reply = ::reply)),
            FakeSource(SourceType.SMS, history = inbox),
        )
        repository.backfill(SourceType.SMS)
        repository.runModelWork(ModelWorkRequest(SourceType.SMS))
        val item = repository.state.value.reviewQueue.single()
        assertEquals(newer.id, item.id)

        repository.confirm(item.id, item.proposal!!.copy(amount = Money(100_000, Currency.INR)))

        assertEquals(1, store.templates.size)
        assertEquals(MessageOutcome.CONFIRMED, repository.trace(newer).outcome)
    }

    @Test
    fun `without the model file the pipeline runs templates only and says why`() = runTest {
        val model = FakeExtractionModel(availability = ModelAvailability.Missing("/sdcard/models/gemma.litertlm"))
        val repository = repository(model, FakeSource(SourceType.SMS, history = inbox))

        repository.backfill(SourceType.SMS)

        assertEquals(
            ModelStatus.Lite(LiteReason.Missing("/sdcard/models/gemma.litertlm")),
            repository.modelStatus.value,
        )
        assertTrue("no background work in lite mode", scheduler.scheduled.isEmpty())
        assertEquals(setOf(ReviewReason.NO_PARSER), repository.trace(older).reviewReasons)
        assertEquals(ModelRunOutcome.Lite, repository.runModelWork(ModelWorkRequest()))
        assertEquals(2, repository.state.value.reviewQueue.size)
        assertEquals(0, model.loads)
    }

    @Test
    fun `a model that fails to load leaves the messages in review, never a crash`() = runTest {
        val model = FakeExtractionModel(loadFailure = UnsatisfiedLinkError("no GPU or CPU backend"))
        val repository = repository(model, FakeSource(SourceType.SMS, history = inbox))
        repository.backfill(SourceType.SMS)

        assertEquals(ModelRunOutcome.Lite, repository.runModelWork(ModelWorkRequest()))

        assertTrue(repository.modelStatus.value.isLite)
        assertEquals(2, repository.state.value.modelQueue.waiting)
        assertEquals(MessageOutcome.NEEDS_REVIEW, repository.trace(older).outcome)
    }

    @Test
    fun `a model process killed mid-message is started again and the message read`() = runTest {
        val engine = FakeLlmEngine(reply = ::reply, deaths = 1)
        val model = FakeExtractionModel(engine)
        val repository = repository(model, FakeSource(SourceType.SMS, history = inbox))
        repository.backfill(SourceType.SMS)

        assertEquals(ModelRunOutcome.Done, repository.runModelWork(ModelWorkRequest(SourceType.SMS)))

        assertEquals(2, model.loads)
        assertEquals(MessageOutcome.ACCEPTED, repository.trace(older).outcome)
        assertEquals(0, repository.state.value.modelQueue.waiting)
        assertFalse(repository.modelStatus.value.isLite)
    }

    @Test
    fun `unplugged work stops at its limit and leaves the rest waiting`() = runTest {
        val repository = repository(
            FakeExtractionModel(FakeLlmEngine(reply = ::reply)),
            FakeSource(SourceType.SMS, history = inbox),
        )
        repository.backfill(SourceType.SMS)

        assertEquals(ModelRunOutcome.MoreLeft, repository.runModelWork(ModelWorkRequest(SourceType.SMS), 1))
        assertEquals(1, repository.state.value.modelQueue.waiting)
        assertEquals(MessageOutcome.NEEDS_REVIEW, repository.trace(older).outcome)
        assertEquals(ModelRunOutcome.Done, repository.runModelWork(ModelWorkRequest(SourceType.SMS)))
        assertEquals(MessageOutcome.ACCEPTED, repository.trace(older).outcome)
    }

    @Test
    fun `after a restart the work reads the inbox again and reuses the stored answers`() = runTest {
        val first = repository(
            FakeExtractionModel(FakeLlmEngine(reply = ::reply)),
            FakeSource(SourceType.SMS, history = inbox),
        )
        first.backfill(SourceType.SMS)
        first.runModelWork(ModelWorkRequest(SourceType.SMS))
        val ledger = store.ledger

        // A new process: the messages are gone, the ledger and the answers are stored.
        val model = FakeExtractionModel(FakeLlmEngine(reply = ::reply))
        val restarted = repository(model, FakeSource(SourceType.SMS, history = inbox))
        runCurrent()
        // It caught up on its own: the inbox read again, the restored ledger left behind.
        assertFalse(restarted.state.value.restored)

        assertEquals(ModelRunOutcome.Done, restarted.runModelWork(ModelWorkRequest(SourceType.SMS)))

        assertEquals("every answer came from the store", 0, model.loads)
        assertEquals(2, restarted.state.value.modelQueue.fromStore)
        assertEquals(MessageOutcome.ACCEPTED, restarted.trace(older).outcome)
        assertEquals(ledger.transactions.map { it.amount }, store.ledger.transactions.map { it.amount })
    }

    @Test
    fun `clearing everything or loading a persona stops the model's work`() = runTest {
        val repository = repository(FakeExtractionModel(), FakeSource(SourceType.SMS, history = inbox))
        repository.backfill(SourceType.SMS)
        repository.clearAll()
        repository.loadPersona("student", withStatements = false)
        assertEquals(2, scheduler.cancels)
    }

    @Test
    fun `a live message waits for the background work when the model isn't loaded`() = runTest {
        val sms = FakeSource(SourceType.SMS)
        val model = FakeExtractionModel(FakeLlmEngine(reply = ::reply))
        val repository = repository(model, sms)
        runCurrent()

        sms.liveFeed.emit(older)
        runCurrent()

        assertEquals(MessageOutcome.NEEDS_REVIEW, repository.trace(older).outcome)
        assertEquals(listOf(ModelWorkRequest() to false), scheduler.scheduled)
        assertEquals(0, model.loads)
    }

    @Test
    fun `cancelling the work stops the model and keeps the messages waiting`() = runTest {
        val engine = FakeLlmEngine(reply = ::reply, chunkDelayMillis = 1_000)
        val repository = repository(FakeExtractionModel(engine), FakeSource(SourceType.SMS, history = inbox))
        repository.backfill(SourceType.SMS)

        val work = backgroundScope.launch { repository.runModelWork(ModelWorkRequest(SourceType.SMS)) }
        runCurrent()
        assertTrue(repository.state.value.modelQueue.running)
        work.cancel()
        runCurrent()

        val state = repository.state.value
        assertFalse(state.modelQueue.running)
        assertEquals(2, state.modelQueue.waiting)
        assertEquals(1, engine.unloads)
        assertEquals(MessageOutcome.NEEDS_REVIEW, repository.trace(newer).outcome)
    }

    @Test
    fun `model readings keep their printed currency, and an unmarked amount is in the home currency`() = runTest {
        // QA-08: a euro phone with no region pack; nothing here is rupees.
        val dollars = sms("You spent $42.10 at Corner Cafe with card ending 4821", "KESTREL", "09:00:00")
        val unmarked = sms("You spent 23.75 at Harbour Deli with card ending 4821", "KESTREL", "10:00:00")
        fun answer(prompt: String): List<String> {
            val deli = prompt.contains("Harbour Deli")
            val amount = if (deli) "23.75" else "42.10"
            val merchant = if (deli) "Harbour Deli" else "Corner Cafe"
            return listOf(
                """{"is_txn": true, "kind": "PURCHASE", "amount": "$amount", "direction": "DEBIT", """ +
                    """"account_last4": "4821", "merchant": "$merchant", "ref_no": null, """ +
                    """"balance": null, "date": null}""",
            )
        }
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repository = DefaultPipelineRepository(
            homeCurrency = { Currency.EUR },
            store = store,
            sources = listOf(FakeSource(SourceType.SMS, history = listOf(dollars, unmarked))),
            fixtureFiles = TestFixtures.files,
            statementReader = FakeStatementReader(),
            scope = backgroundScope,
            workDispatcher = dispatcher,
            model = ExtractionModelHost(FakeExtractionModel(FakeLlmEngine(reply = ::answer)), {
                TestPrompts.s1
            }, dispatcher),
            answers = answers,
            modelWorkScheduler = scheduler,
        )
        repository.backfill(SourceType.SMS)
        assertEquals(ModelRunOutcome.Done, repository.runModelWork(ModelWorkRequest(SourceType.SMS)))

        assertEquals(Money(42_10, Currency.USD), repository.trace(dollars).extraction!!.amount)
        assertEquals(Money(23_75, Currency.EUR), repository.trace(unmarked).extraction!!.amount)
        assertEquals(
            setOf(Money(42_10, Currency.USD), Money(23_75, Currency.EUR)),
            repository.state.value.ledger.transactions.map { it.amount }.toSet(),
        )
    }
}
