package com.manikant.valo.feature.debug.impl

import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.ImportedStatement
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.data.pipeline.TotalKind
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.review.ReviewReason
import com.manikant.valo.feature.debug.impl.month.MonthViewModel
import com.manikant.valo.feature.debug.impl.review.FormError
import com.manikant.valo.feature.debug.impl.review.ReviewViewModel
import com.manikant.valo.feature.debug.impl.statement.ImportViewModel
import com.manikant.valo.feature.debug.impl.statement.TargetMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ActionViewModelsTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repository = FakePipelineRepository(TestLedger.state)

    @Test
    fun `the month view opens on the latest month and steps through the persona's months`() = runTest {
        val viewModel = MonthViewModel(repository, UnconfinedTestDispatcher(testScheduler))
        val state = collect(viewModel.uiState)
        assertEquals(YearMonth(2026, 2), state.value.month)
        assertFalse(state.value.hasNext)

        viewModel.previous()

        assertEquals(YearMonth(2026, 1), state.value.month)
        assertTrue(state.value.hasNext)
        assertFalse(state.value.hasPrevious)
        val report = state.value.report!!
        assertEquals(TestLedger.inr(500), report.spent.total)
        assertEquals(TestLedger.inr(500), state.value.expected(TotalKind.SPENT))
        assertTrue(report.checks.first { it.kind == TotalKind.SPENT }.matches)
        assertEquals(report.checks.count { it.matches }, state.value.matching)
        assertEquals("salaried", state.value.persona)
    }

    @Test
    fun `real capture has months from the ledger and no truth to check`() = runTest {
        repository.state.value = TestLedger.state.copy(fixture = null)
        val state = collect(MonthViewModel(repository, UnconfinedTestDispatcher(testScheduler)).uiState)

        assertEquals(listOf(YearMonth(2026, 1), YearMonth(2026, 2)), state.value.months)
        assertTrue(state.value.report!!.checks.isEmpty())
        assertNull(state.value.expected(TotalKind.SPENT))
    }

    @Test
    fun `an item without a reading opens the editor, which reads only what was typed`() = runTest {
        val viewModel = ReviewViewModel(repository)
        val state = collect(viewModel.uiState)
        val item = state.value.items.single()

        viewModel.confirm(item)
        val form = state.value.editing!!
        assertEquals("2026-01-12", form.date)
        assertTrue(repository.confirmed.isEmpty())

        viewModel.update { it.copy(amount = "two fifty") }
        viewModel.saveEdit()
        assertEquals(FormError.AMOUNT, state.value.editing!!.shownError)

        viewModel.update { it.copy(amount = "250.00", last4 = "11") }
        viewModel.saveEdit()
        assertEquals(FormError.LAST4, state.value.editing!!.shownError)

        viewModel.update { it.copy(last4 = "1111", kind = TxnKind.INTERNAL_TRANSFER) }
        viewModel.saveEdit()
        assertNull(state.value.editing)
        val (id, correction) = repository.confirmed.single()
        assertEquals("m3", id)
        assertEquals(TestLedger.inr(250), correction!!.amount)
        assertEquals(Direction.DEBIT, correction.direction)
        assertEquals(TxnKind.INTERNAL_TRANSFER, correction.kind)
        assertEquals(LocalDate(2026, 1, 12), correction.date)
        assertEquals(ParsedBy.USER, correction.parsedBy)
    }

    @Test
    fun `a reading is confirmed as proposed, and dismissing says no money moved`() = runTest {
        val proposed = TestLedger.reviewItem.copy(proposal = TestLedger.reading.copy(rawMessageId = "m3"))
        repository.state.value = TestLedger.state.copy(reviewQueue = listOf(proposed))
        val viewModel = ReviewViewModel(repository)
        collect(viewModel.uiState)

        viewModel.confirm(proposed)
        viewModel.dismiss(proposed)

        assertEquals(listOf("m3" to null), repository.confirmed)
        assertEquals(listOf("m3"), repository.dismissed)
    }

    @Test
    fun `a reading from an unexpected sender can be confirmed once or with its sender trusted`() = runTest {
        val reasons = setOf(ReviewReason.UNEXPECTED_SENDER)
        val once = TestLedger.reviewItem.copy(
            proposal = TestLedger.reading.copy(rawMessageId = "m3"),
            reasons = reasons,
        )
        val trusted = once.copy(message = once.message.copy(id = "m4"))
        repository.state.value = TestLedger.state.copy(reviewQueue = listOf(once, trusted))
        val viewModel = ReviewViewModel(repository)
        collect(viewModel.uiState)

        viewModel.confirm(once)
        viewModel.confirmAndTrustSender(trusted)

        assertEquals(listOf("m3", "m4"), repository.confirmed.map { it.first })
        assertEquals(listOf("m4"), repository.trustedSenders)
    }

    @Test
    fun `an import needs a file and an instrument, and sends the password once`() = runTest {
        val viewModel = ImportViewModel(repository)
        val state = collect(viewModel.uiState)
        assertFalse(state.value.canImport)

        viewModel.pick(PDF)
        viewModel.setMode(TargetMode.NEW)
        assertFalse("a new account needs its issuer", state.value.canImport)
        viewModel.setType(InstrumentType.BNPL)
        viewModel.setIssuer("LaterLane")
        viewModel.setPassword("ddmm1990")
        repository.importOutcome = StatementImportOutcome.Failed(ImportProblem.WrongPassword)

        viewModel.import()

        assertEquals(
            Triple(PDF, "ddmm1990", StatementTarget.New(InstrumentType.BNPL, "LaterLane")),
            repository.imports.single(),
        )
        assertEquals("", state.value.form.password)
        assertTrue(state.value.needsPassword)
    }

    @Test
    fun `an import for a known instrument shows how the statement met the ledger`() = runTest {
        val viewModel = ImportViewModel(repository)
        val state = collect(viewModel.uiState)
        val summary = ImportedStatement(
            "s1", "jan.csv", "acc", InstrumentType.BANK_ACCOUNT, LocalDate(2026, 1, 1), LocalDate(2026, 1, 31),
            TestLedger.inr(10_000), TestLedger.inr(8_500), lines = 2, matched = 2, added = 0, rejected = false,
        )
        repository.importOutcome = StatementImportOutcome.Imported(summary)

        viewModel.pick(PickedFile("content://x/2", "jan.csv", isPdf = false))
        viewModel.pickInstrument("acc")
        viewModel.setPassword("ignored for CSV")
        viewModel.import()

        val (_, password, target) = repository.imports.single()
        assertNull(password)
        assertEquals(StatementTarget.Existing("acc", InstrumentType.BANK_ACCOUNT), target)
        assertEquals(StatementImportOutcome.Imported(summary), state.value.form.outcome)
    }

    private companion object {
        val PDF = PickedFile("content://x/1", "statement.pdf", isPdf = true)
    }
}
