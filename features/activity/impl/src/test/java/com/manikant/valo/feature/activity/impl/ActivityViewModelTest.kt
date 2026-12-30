package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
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

    private fun viewModel() = ActivityViewModel(
        pipeline,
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
}
