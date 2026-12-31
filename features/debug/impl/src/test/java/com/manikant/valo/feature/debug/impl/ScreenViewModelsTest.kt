package com.manikant.valo.feature.debug.impl

import com.manikant.valo.core.data.llm.LiteReason
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.core.data.llm.ModelWorkState
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.CaptureSourceStatus
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.data.pipeline.ModelQueue
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.feature.debug.impl.accounts.AccountLedgerViewModel
import com.manikant.valo.feature.debug.impl.accounts.AccountsViewModel
import com.manikant.valo.feature.debug.impl.hub.Dataset
import com.manikant.valo.feature.debug.impl.hub.HubViewModel
import com.manikant.valo.feature.debug.impl.messages.MessageDetailViewModel
import com.manikant.valo.feature.debug.impl.messages.MessagesViewModel
import com.manikant.valo.feature.debug.impl.sources.SourcesViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScreenViewModelsTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repository = FakePipelineRepository(TestLedger.state)

    @Test
    fun `the hub names the dataset and counts what is in it`() = runTest {
        val state = collect(HubViewModel(repository, Dispatchers.Main).uiState)

        assertEquals(Dataset.Persona("salaried"), state.value.dataset)
        assertEquals(4, state.value.messages)
        assertEquals(1, state.value.reviewItems)
        assertEquals(4, state.value.transactions)

        repository.state.value = PipelineState()
        assertEquals(Dataset.Empty, state.value.dataset)
        repository.state.value = PipelineState(ledger = TestLedger.ledger, restored = true)
        assertEquals(Dataset.Restored, state.value.dataset)
        // Before the stored ledger has been read, the hub says so rather than "no data yet".
        repository.state.value = PipelineState(activity = Activity(ActivityKind.RESTORING))
        assertEquals(Dataset.Restoring, state.value.dataset)
    }

    @Test
    fun `the hub shows lite mode, the model's progress and who read the messages, and runs or stops the work`() =
        runTest {
            val viewModel = HubViewModel(repository, Dispatchers.Main)
            val state = collect(viewModel.uiState)

            assertEquals(ModelStatus.Lite(LiteReason.NoRuntime), state.value.model.status)
            val traces = repository.state.value.messages
            val byTemplate = traces.count { it.outcome == MessageOutcome.ACCEPTED }
            assertEquals(byTemplate, state.value.model.acceptedBy.values.sum())

            repository.modelStatus.value = ModelStatus.Ready("GPU")
            repository.modelWork.value = ModelWorkState.Running
            repository.state.value = repository.state.value.copy(
                modelQueue = ModelQueue(waiting = 3, running = true, read = 4, modelMillis = 6_000, modelTurns = 2),
            )
            assertEquals(ModelStatus.Ready("GPU"), state.value.model.status)
            assertEquals(ModelWorkState.Running, state.value.model.work)
            assertEquals(3_000L, state.value.model.queue.averageMillis)

            viewModel.runModel()
            viewModel.cancelModel()
            viewModel.retryModel()
            val calls = Triple(repository.modelWorkStarts, repository.modelWorkCancels, repository.modelRetries)
            assertEquals(Triple(2, 1, 1), calls)
        }

    @Test
    fun `data sources load a persona with the chosen options and compare it with the truth`() = runTest {
        val viewModel = SourcesViewModel(repository, Dispatchers.Main)
        val state = collect(viewModel.uiState)

        viewModel.setWithStatements(false)
        viewModel.loadPersona("student")

        assertEquals(listOf(Triple("student", false, true)), repository.loads)
        val comparison = state.value.comparison!!
        assertTrue(comparison.messages.matches)
        // #243 QA-69: the one transaction the ledger lacks is a cash spend nothing reported, so it
        // is counted apart, not as a mismatch.
        assertEquals(4, comparison.transactions.ours)
        assertEquals(4, comparison.transactions.truth)
        assertTrue(comparison.transactions.matches)
        assertEquals(1, comparison.unreported)
        assertEquals(2, state.value.outcomes[MessageOutcome.ACCEPTED])
    }

    @Test
    fun `a persona load's progress is counted on the work dispatcher, not the main thread (QA-15)`() = runTest {
        // Its own scheduler: nothing runs there until the test lets it, whatever the main thread does.
        val work = StandardTestDispatcher(TestCoroutineScheduler())
        val pipeline = FakePipelineRepository()
        val state = collect(SourcesViewModel(pipeline, work).uiState)

        // A persona load publishing progress, as it does every few dozen messages.
        val loading = Activity(ActivityKind.LOADING_PERSONA, 50)
        pipeline.state.value = TestLedger.state.copy(activity = loading)
        testScheduler.advanceUntilIdle()
        assertNull("nothing is worked out on the main thread", state.value.activity)

        work.scheduler.advanceUntilIdle()
        testScheduler.advanceUntilIdle()
        assertEquals(loading, state.value.activity)
    }

    @Test
    fun `data sources show SMS only when the build has it, and re-read access on return`() = runTest {
        val viewModel = SourcesViewModel(repository, Dispatchers.Main)
        val state = collect(viewModel.uiState)
        assertNull(state.value.sms)

        repository.sources = repository.sources + CaptureSourceStatus(SourceType.SMS, false, listOf("p.READ"))
        viewModel.refreshSources()
        assertEquals(listOf("p.READ"), state.value.sms!!.requiredPermissions)

        viewModel.backfill(200)
        assertEquals(listOf<Int?>(200), repository.backfills)
        assertEquals(200, state.value.choices.lastBackfill)
    }

    @Test
    fun `clearing all data asks first`() = runTest {
        val viewModel = SourcesViewModel(repository, Dispatchers.Main)
        val state = collect(viewModel.uiState)

        viewModel.askToClear()
        assertTrue(state.value.choices.confirmingClear)
        viewModel.cancelClear()
        assertEquals(0, repository.clears)

        viewModel.askToClear()
        viewModel.clearAll()
        assertEquals(1, repository.clears)
        assertFalse(state.value.choices.confirmingClear)
    }

    @Test
    fun `messages filter by outcome and by class, and a second tap clears the filter`() = runTest {
        val viewModel = MessagesViewModel(repository)
        val state = collect(viewModel.uiState)
        assertEquals(listOf("m4", "m3", "m2", "m1"), state.value.rows.map { it.messageId })

        viewModel.toggleOutcome(MessageOutcome.ACCEPTED)
        assertEquals(listOf("m2", "m1"), state.value.rows.map { it.messageId })

        viewModel.toggleClass(MessageClass.OTP)
        assertTrue(state.value.rows.isEmpty())

        viewModel.toggleOutcome(MessageOutcome.ACCEPTED)
        assertEquals(listOf("m4"), state.value.rows.map { it.messageId })
        assertEquals(mapOf(MessageClass.TRANSACTION to 3, MessageClass.OTP to 1), state.value.classes)
    }

    @Test
    fun `messages filter by the parser that read them, and say which one did`() = runTest {
        val viewModel = MessagesViewModel(repository)
        val state = collect(viewModel.uiState)
        assertEquals(mapOf(ParsedBy.TEMPLATE to 2), state.value.parsers)
        assertEquals(listOf(null, null, ParsedBy.TEMPLATE, ParsedBy.TEMPLATE), state.value.rows.map { it.parsedBy })

        viewModel.toggleParser(ParsedBy.TEMPLATE)
        assertEquals(listOf("m2", "m1"), state.value.rows.map { it.messageId })

        viewModel.toggleParser(ParsedBy.LLM)
        assertTrue("nothing here was read by the model", state.value.rows.isEmpty())

        viewModel.toggleParser(ParsedBy.LLM)
        assertEquals(4, state.value.rows.size)
    }

    @Test
    fun `a message is traced to its transaction, its sources and the other leg of its transfer`() = runTest {
        val state = collect(MessageDetailViewModel("m2", repository).uiState)

        val view = state.value.transaction!!
        assertEquals("t2", view.transaction.id)
        assertEquals("Kestrel ••1111", view.instrument)
        assertEquals(listOf("m2"), view.sources.map { it.messageId })
        val link = view.links.single()
        assertEquals(LinkType.TRANSFER_PAIR, link.type)
        assertTrue(link.outgoing)
        assertEquals("t3", link.other!!.id)
        assertEquals("Heron card ••2222", link.otherInstrument)
        assertNull("the card leg came from a statement, not a message", link.otherMessageId)
    }

    @Test
    fun `a message that became no transaction says so`() = runTest {
        val state = collect(MessageDetailViewModel("m4", repository).uiState)

        assertEquals(MessageOutcome.DROPPED, state.value.trace!!.outcome)
        assertNull(state.value.transaction)
        assertNull(collect(MessageDetailViewModel("gone", repository).uiState).value.trace)
    }

    @Test
    fun `accounts list each instrument with its balance`() = runTest {
        val rows = collect(AccountsViewModel(repository, Dispatchers.Main).uiState).value.rows

        val account = rows.first { it.instrument.id == "acc" }
        assertEquals(3, account.transactions)
        assertTrue(account.anchored)
        assertEquals(TestLedger.inr(11_000), account.balance)
        val card = rows.first { it.instrument.id == "card" }
        assertFalse("card messages print the limit, not the balance", card.anchored)
        assertEquals(TestLedger.inr(1_000), card.balance)
    }

    @Test
    fun `an account's ledger runs its balance and flags printed balances that differ`() = runTest {
        val state = collect(AccountLedgerViewModel("acc", repository).uiState).value

        assertEquals(listOf("t4", "t2", "t1"), state.lines.map { it.transaction.id })
        assertEquals(listOf(11_000L, 9_000L, 10_000L).map(TestLedger::inr), state.lines.map { it.running })
        assertEquals(listOf(true, false, false), state.lines.map { it.printedMatches })
        assertEquals(2, state.printedMismatches)
        assertEquals("Udupi Tiffin House", state.lines.last().merchant)
    }
}
