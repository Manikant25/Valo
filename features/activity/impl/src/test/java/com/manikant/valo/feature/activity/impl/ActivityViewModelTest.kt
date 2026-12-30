package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun txn(id: String, at: String, minorAmount: Long) = Transaction(
        id = id,
        instrumentId = "acct",
        kind = TxnKind.PURCHASE,
        amount = Money(minorAmount, Currency.INR),
        direction = Direction.DEBIT,
        occurredAt = Instant.parse(at),
        merchantId = "k-$id",
        counterparty = null,
        categoryId = "groceries",
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )

    private val ledger = LedgerView(
        instruments = emptyList(),
        transactions = listOf(
            txn("old", "2026-11-02T05:00:00Z", 30_000),
            txn("new", "2026-12-20T05:00:00Z", 45_000),
        ),
        sources = emptyList(),
        links = emptyList(),
        cycles = emptyList(),
        merchantNames = mapOf("old" to "Fresh Fields", "new" to "Green Basket"),
        homeCurrency = Currency.INR,
        zone = TimeZone.UTC,
    )

    private val pipeline = FakePipelineRepository(PipelineState(ledger = ledger, restored = true))

    private val reports = FakeNumberReports()

    private fun viewModel() = ActivityViewModel(
        pipeline,
        reports,
        FakeReceiptPhotos(),
        today = { LocalDate(2026, 12, 24) },
        worker = dispatcher,
    )

    @Test
    fun `search narrows the list once typing pauses, and shows a summary`() = runTest(dispatcher) {
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        assertEquals(2, vm.state.value.days.sumOf { it.rows.size })
        assertNull(vm.state.value.summary)

        vm.search("basket")
        assertEquals("basket", vm.query.value)
        advanceTimeBy(50)
        assertEquals(2, vm.state.value.days.sumOf { it.rows.size })
        advanceUntilIdle()
        assertEquals(listOf("new"), vm.state.value.days.flatMap { it.rows }.map { it.id })
        assertEquals(Money(45_000, Currency.INR), vm.state.value.summary?.spent)
    }

    @Test
    fun `filters apply, nothing matching says so, and clear brings everything back`() = runTest(dispatcher) {
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect {} }
        vm.setFilter { it.copy(period = ActivityPeriod.LAST_MONTH) }
        advanceUntilIdle()
        assertEquals(listOf("old"), vm.state.value.days.flatMap { it.rows }.map { it.id })

        vm.setFilter { it.copy(categoryIds = setOf("rent")) }
        advanceUntilIdle()
        assertTrue(vm.state.value.noMatches)
        assertEquals(2, vm.state.value.filter.activeFilters)

        vm.clear()
        advanceUntilIdle()
        val state = vm.state.first { it.filter.isDefault }
        assertEquals(2, state.days.sumOf { it.rows.size })
    }

    @Test
    fun `a named tag becomes a category id, a v1 name its v1 id, and a blank name nothing`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.tag("new", name = "Vegetable seller")
        vm.tag("new", name = "Groceries")
        vm.tag("old", categoryId = "gym")
        vm.tag("old", name = "  ")
        vm.untag("old")
        advanceUntilIdle()
        assertEquals(
            listOf("new" to "vegetable_seller", "new" to "groceries", "old" to "gym", "old" to null),
            pipeline.tagged,
        )
    }

    @Test
    fun `payments can be tagged, and those with no category ask for one`() = runTest(dispatcher) {
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        val rows = vm.state.value.days.flatMap { it.rows }
        assertTrue(rows.all { it.taggable })
        assertTrue(rows.none { it.wantsTag })
    }

    @Test
    fun `an edit keeps what was changed before, and a captured row sends no amount or date`() = runTest(dispatcher) {
        pipeline.state.value = pipeline.state.value.copy(
            transactionEdits = listOf(TransactionEdit("new", payee = "Corner shop")),
        )
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        val row = vm.state.value.days.flatMap { it.rows }.first { it.id == "new" }

        vm.edit(
            row,
            RowChange(
                payee = row.title.orEmpty(),
                note = "party",
                kind = TxnKind.INTERNAL_TRANSFER,
                amount = Money(1, Currency.INR),
                date = LocalDate(2020, 1, 1),
            ),
        )
        vm.remove(row)
        vm.restore(row.copy(manual = true))
        vm.remove(row.copy(manual = true))
        advanceUntilIdle()

        val saved = pipeline.edited
        assertEquals(
            TransactionEdit("new", payee = "Corner shop", note = "party", kind = TxnKind.INTERNAL_TRANSFER),
            saved[0],
        )
        assertEquals(TransactionEdit.Hidden.EXCLUDED, saved[1].hidden)
        assertEquals(TransactionEdit.Hidden.NONE, saved[2].hidden)
        assertEquals(TransactionEdit.Hidden.DELETED, saved[3].hidden)
    }

    @Test
    fun `excluded payments are listed only when the type filter asks for them`() = runTest(dispatcher) {
        pipeline.state.value = pipeline.state.value.copy(
            excludedTransactions = listOf(txn("gone", "2026-12-10T05:00:00Z", 9_900)),
        )
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        assertTrue(vm.state.value.days.flatMap { it.rows }.none { it.id == "gone" })

        vm.setFilter { it.copy(flows = setOf(ActivityFlow.EXCLUDED)) }
        advanceUntilIdle()
        val rows = vm.state.value.days.flatMap { it.rows }
        assertEquals(listOf("gone"), rows.map { it.id })
        assertTrue(rows.single().excluded)
        assertEquals("excluded money isn't counted", Money(0, Currency.INR), vm.state.value.summary?.spent)
    }

    @Test
    fun `a number that looks wrong is reported without the amount, and the user's fix is a correction`() =
        runTest(dispatcher) {
            val vm = viewModel()
            backgroundScope.launch { vm.state.collect {} }
            advanceUntilIdle()
            val row = vm.state.value.days.flatMap { it.rows }.first { it.id == "new" }

            vm.looksWrong(row, WrongNumber(NumberProblem.WRONG_AMOUNT, amount = Money(46_000, Currency.INR)))
            vm.looksWrong(row, WrongNumber(NumberProblem.DUPLICATE))
            vm.looksWrong(row, WrongNumber(NumberProblem.OTHER))
            vm.undoCorrection(row)
            advanceUntilIdle()

            assertEquals(
                listOf(NumberProblem.WRONG_AMOUNT, NumberProblem.DUPLICATE, NumberProblem.OTHER),
                reports.reports.value.map { it.problem },
            )
            assertTrue(reports.reports.value.all { it.subject == ReportSubject.transaction("new") })
            assertEquals(
                TransactionEdit("new", amount = Money(46_000, Currency.INR), correction = true),
                pipeline.edited[0],
            )
            assertEquals(TransactionEdit.Hidden.EXCLUDED, pipeline.edited[1].hidden)
            assertEquals("something else only reports", 3, pipeline.edited.size)
            assertEquals(TransactionEdit("new"), pipeline.edited[2])
        }

    private fun viewModelWithPhotos(vararg kept: String, sourceRef: String): ActivityViewModel {
        val source = TxnSource("new", SourceType.QUICK_ADD, sourceRef, ParsedBy.USER)
        return ActivityViewModel(
            FakePipelineRepository(PipelineState(ledger = ledger.copy(sources = listOf(source)), restored = true)),
            reports,
            FakeReceiptPhotos(*kept),
            today = { LocalDate(2026, 12, 24) },
            worker = dispatcher,
        )
    }

    @Test
    fun `a payment from a receipt with a kept photo names the photo`() = runTest(dispatcher) {
        val vm = viewModelWithPhotos("receipt-1", sourceRef = "receipt-1")
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        assertEquals("receipt-1", vm.detail("new")?.receiptPhotoId)
    }

    @Test
    fun `a payment with no kept photo names none`() = runTest(dispatcher) {
        val vm = viewModelWithPhotos("other", sourceRef = "receipt-1")
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        assertNull(vm.detail("new")?.receiptPhotoId)
        assertNull(vm.detail("old")?.receiptPhotoId)
    }

    @Test
    fun `a rate is set for the amount's currency on its day, in the home currency, and can be forgotten`() =
        runTest(dispatcher) {
            val vm = viewModel()
            val row = ActivityPreviewData.rows.first { it.amount.currency == Currency.EUR }
            vm.setRate(row, "90.5")
            vm.setRate(row, "not a number")
            vm.setRate(row, null)
            advanceUntilIdle()
            val key = Triple(Currency.EUR, Currency.INR, row.date)
            assertEquals(
                listOf(
                    key to com.manikant.valo.core.model.fx.FxRate.parse(Currency.EUR, Currency.INR, row.date, "90.5"),
                    key to null,
                ),
                pipeline.rates,
            )
        }
}
