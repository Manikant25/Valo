package com.manikant.valo.feature.onboarding.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.ImportedStatement
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnSource
import com.manikant.valo.feature.onboarding.impl.sources.DataSourcesViewModel
import com.manikant.valo.feature.onboarding.impl.sources.LiveSource
import com.manikant.valo.feature.onboarding.impl.steps.ImportStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class DataSourcesViewModelTest {

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `each source shows its access and the day it last captured`() = runTest {
        val sources = FakeSources(sms = true, smsAccess = true, notificationAccess = false)
        val ledger = LedgerView.EMPTY.copy(
            transactions = listOf(
                transaction("t1", "2026-12-20T12:00:00Z"),
                transaction("t2", "2026-12-22T12:00:00Z"),
                transaction("t3", "2026-12-18T12:00:00Z"),
            ),
            sources = listOf(
                TxnSource("t1", SourceType.SMS, "m1", ParsedBy.TEMPLATE),
                TxnSource("t2", SourceType.SMS, "m2", ParsedBy.TEMPLATE),
                TxnSource("t3", SourceType.QUICK_ADD, "q1", ParsedBy.USER),
            ),
        )
        val pipeline = FakePipeline(
            sources,
            PipelineState(ledger = ledger, statements = listOf(statement(LocalDate(2026, 11, 30)))),
        )
        val viewModel = DataSourcesViewModel(pipeline, FakeNotificationApps(), Dispatchers.Main)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        val state = viewModel.state.value

        assertEquals(LiveSource(hasAccess = true, lastCaptured = LocalDate(2026, 12, 22)), state.sms)
        assertEquals(LiveSource(hasAccess = false, lastCaptured = null), state.notifications)
        assertEquals(LocalDate(2026, 11, 30), state.lastStatement)
        assertEquals(LocalDate(2026, 12, 18), state.lastQuickAdd)
        assertTrue(state.directApkBuild)
        assertTrue("nothing to ask for once texts are allowed", state.smsPermissions.isEmpty())
    }

    /** #243 QA-64: a statement import shows, even when the statement list itself isn't at hand. */
    @Test
    fun `statement transactions count as an imported statement`() = runTest {
        val ledger = LedgerView.EMPTY.copy(
            transactions = listOf(transaction("t1", "2026-11-28T12:00:00Z"), transaction("t2", "2026-11-14T12:00:00Z")),
            sources = listOf(
                TxnSource("t1", SourceType.STATEMENT, "row-1", ParsedBy.TEMPLATE),
                TxnSource("t2", SourceType.STATEMENT, "row-2", ParsedBy.TEMPLATE),
            ),
        )
        val pipeline = FakePipeline(FakeSources(sms = false), PipelineState(ledger = ledger, restored = true))
        val viewModel = DataSourcesViewModel(pipeline, FakeNotificationApps(), Dispatchers.Main)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

        assertEquals(LocalDate(2026, 11, 28), viewModel.state.value.lastStatement)
    }

    /** #243 QA-64: a persona's transactions dated after today never make "Last captured" a future day. */
    @Test
    fun `last captured is never after today`() = runTest {
        val ledger = LedgerView.EMPTY.copy(
            transactions = listOf(transaction("t1", "2026-12-18T12:00:00Z"), transaction("t2", "2026-12-31T12:00:00Z")),
            sources = listOf(
                TxnSource("t1", SourceType.SMS, "m1", ParsedBy.TEMPLATE),
                TxnSource("t2", SourceType.SMS, "m2", ParsedBy.TEMPLATE),
            ),
        )
        val pipeline = FakePipeline(FakeSources(sms = true, smsAccess = true), PipelineState(ledger = ledger))
        val viewModel = DataSourcesViewModel(
            pipeline,
            FakeNotificationApps(),
            Dispatchers.Main,
            today = { LocalDate(2026, 12, 20) },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

        assertEquals(LocalDate(2026, 12, 18), viewModel.state.value.sms?.lastCaptured)
    }

    @Test
    fun `the Play build has no texts card`() = runTest {
        val viewModel =
            DataSourcesViewModel(FakePipeline(FakeSources(sms = false)), FakeNotificationApps(), Dispatchers.Main)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        val state = viewModel.state.value
        assertNull(state.sms)
        assertFalse(state.directApkBuild)
        assertNull(state.lastStatement)
    }

    @Test
    fun `access is re-read on coming back, and a refused dialog switches to App info`() = runTest {
        val sources = FakeSources(sms = true, smsAccess = false)
        val viewModel = DataSourcesViewModel(FakePipeline(sources), FakeNotificationApps(), Dispatchers.Main)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        assertEquals(listOf(FakeSources.READ_SMS), viewModel.state.value.smsPermissions)

        viewModel.onSmsResult(granted = false)
        assertTrue(viewModel.state.value.smsDenied)

        sources.smsAccess = true
        viewModel.refresh()
        assertEquals(true, viewModel.state.value.sms?.hasAccess)
        assertFalse("allowed now, so nothing was refused", viewModel.state.value.smsDenied)
    }

    @Test
    fun `the app switches change whose notifications are read`() = runTest {
        val apps = FakeNotificationApps(
            NotificationApp("com.example.kestrelbank", "Kestrel Bank", known = true, read = true),
            NotificationApp("com.example.chat", "Chat", known = false, read = false),
        )
        val viewModel =
            DataSourcesViewModel(
                FakePipeline(FakeSources(sms = false, notificationAccess = true)),
                apps,
                Dispatchers.Main,
            )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        assertEquals(1, viewModel.state.value.appsRead)

        viewModel.setAppRead("com.example.chat", true)
        assertEquals(2, viewModel.state.value.appsRead)
    }

    @Test
    fun `a locked statement asks for its password, then imports`() = runTest {
        val pipeline = FakePipeline(FakeSources(sms = false))
        val viewModel = DataSourcesViewModel(pipeline, FakeNotificationApps(), Dispatchers.Main)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        val file = PickedFile("content://statement", "statement.pdf", isPdf = true)

        pipeline.importOutcome = StatementImportOutcome.Failed(ImportProblem.NeedsPassword)
        viewModel.importStatement(file, InstrumentType.CREDIT_CARD)
        val locked = viewModel.state.value.importStatus
        assertEquals(ImportStatus.NeedsPassword(file, InstrumentType.CREDIT_CARD, wrong = false), locked)

        pipeline.importOutcome = StatementImportOutcome.Imported(statement(LocalDate(2026, 11, 30)))
        viewModel.importStatement(file, InstrumentType.CREDIT_CARD, "secret".toCharArray())
        assertEquals(ImportStatus.Imported(account = null, 12, 0, 0), viewModel.state.value.importStatus)
        assertEquals(listOf(null, "secret"), pipeline.passwords)

        viewModel.dismissImportStatus()
        assertEquals(ImportStatus.Idle, viewModel.state.value.importStatus)
    }
}

private val EUR = Currency.EUR

private fun transaction(id: String, at: String) = Transaction(
    id = id,
    instrumentId = "acc",
    kind = TxnKind.PURCHASE,
    amount = Money.ofMajor(10, EUR),
    direction = Direction.DEBIT,
    occurredAt = Instant.parse(at),
    merchantId = null,
    counterparty = null,
    categoryId = null,
    refNo = null,
    balanceAfter = null,
    confidence = 1f,
    note = null,
)

private fun statement(end: LocalDate) = ImportedStatement(
    id = "s1",
    name = "statement.pdf",
    instrumentId = "card",
    instrumentType = InstrumentType.CREDIT_CARD,
    periodStart = LocalDate(end.year, end.month, 1),
    periodEnd = end,
    openingBalance = Money.ofMajor(0, EUR),
    closingBalance = Money.ofMajor(0, EUR),
    lines = 12,
    matched = 0,
    added = 12,
    rejected = false,
)
