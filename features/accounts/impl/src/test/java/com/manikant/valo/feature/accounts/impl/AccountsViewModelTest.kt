package com.manikant.valo.feature.accounts.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
class AccountsViewModelTest {

    private val account = instrument("i-2235", InstrumentType.BANK_ACCOUNT, "Northwind Bank ••2235", "2235")
        .copy(confirmedByUser = true)
    private val card = instrument("i-1049", InstrumentType.CREDIT_CARD, "Northwind Card ••1049", "1049")
    private val debit = instrument("i-7781", InstrumentType.DEBIT_CARD, "Debit Card ••7781", "7781")
        .copy(fundedBy = account.id)
    private val sameCard = instrument("i-1049b", InstrumentType.CREDIT_CARD, "NWBANK Credit Card ••1049", "1049")
    private val parent = instrument("i-9001", InstrumentType.CREDIT_CARD, "Kestrel Card ••9001", "9001")

    private val euro = Currency.EUR

    private val ledger = LedgerView(
        instruments = listOf(account, card, debit, sameCard),
        transactions = listOf(
            txn(
                "t1",
                account.id,
                Money(50_000, Currency.INR),
                "2026-01-03T10:00:00Z",
                balance = Money(900_000, Currency.INR),
            ),
            txn(
                "t2",
                account.id,
                Money(20_000, Currency.INR),
                "2026-03-09T10:00:00Z",
                balance = Money(880_000, Currency.INR),
            ),
            txn("t3", card.id, Money(12_000, euro), "2026-02-01T10:00:00Z"),
        ),
        sources = listOf(
            TxnSource("t1", SourceType.SMS, "m1", ParsedBy.TEMPLATE),
            TxnSource("t2", SourceType.STATEMENT, "s1", ParsedBy.STATEMENT),
            TxnSource("t3", SourceType.NOTIFICATION, "m3", ParsedBy.TEMPLATE),
        ),
        links = emptyList(),
        cycles = emptyList(),
        homeCurrency = Currency.INR,
        zone = TimeZone.of("Asia/Kolkata"),
    )
    private val ready = PipelineState(
        ledger = ledger,
        instrumentChoices = listOf(InstrumentChoice(account), InstrumentChoice(parent, notMine = true)),
    )
    private val pipeline = FakePipelineRepository(PipelineState(activity = Activity(ActivityKind.RESTORING)))

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = AccountsViewModel(pipeline, Dispatchers.Main)

    @Test
    fun loadingThenEmptyThenGroupedWithTheOnesToConfirmFirst() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        assertEquals(AccountsUiState.Loading, viewModel.state.value)

        pipeline.state.value = PipelineState()
        assertEquals(AccountsUiState.Empty, viewModel.state.value)

        pipeline.state.value = ready
        val state = viewModel.state.value as AccountsUiState.Ready
        assertEquals(
            listOf(AccountGroup.TO_CONFIRM, AccountGroup.BANK_ACCOUNTS),
            state.groups.map { it.first },
        )
        assertEquals(3, state.toConfirm)
        assertEquals(listOf(parent), state.notMine)

        val main = state.item(account.id)!!
        assertEquals(2, main.transactions)
        assertEquals(listOf(Currency.INR), main.currencies)
        assertEquals(Money(880_000, Currency.INR), main.balance)
        assertEquals(LocalDate(2026, 1, 3), main.firstSeen)
        assertEquals(setOf(SourceType.SMS, SourceType.STATEMENT), main.sources)
        assertEquals(listOf(Currency.EUR), state.item(card.id)!!.currencies)
        assertEquals("EUR €", currencyLabel(Currency.EUR))
        assertEquals(account.label, state.item(debit.id)!!.fundedByLabel)
    }

    @Test
    fun confirmingSendsTheEditAsTheUsersInstrument() = runTest {
        pipeline.state.value = ready
        val viewModel = viewModel()

        viewModel.confirm(
            InstrumentEdit(
                card.id,
                "  Travel card ",
                InstrumentType.CREDIT_CARD,
                account.id,
                statementDay = 3,
                dueDay = 23,
            ),
        )

        val expected = card.copy(label = "Travel card", statementDay = 3, dueDay = 23, confirmedByUser = true)
        assertEquals(listOf(InstrumentChoice(expected)), pipeline.decided)
    }

    @Test
    fun aTypeChangeKeepsOnlyWhatTheNewTypeHas() = runTest {
        pipeline.state.value = ready
        val viewModel = viewModel()

        viewModel.confirm(InstrumentEdit(debit.id, "Spending", InstrumentType.WALLET, account.id, 5, 20))

        val chosen = pipeline.decided.single().instrument
        assertEquals(InstrumentType.WALLET, chosen.type)
        assertEquals("a wallet can be topped up from an account", account.id, chosen.fundedBy)
        assertNull("wallets have no statement day", chosen.statementDay)
        assertTrue(chosen.confirmedByUser)
    }

    @Test
    fun aBlankNameOrAWrongDayIsNotSent() = runTest {
        pipeline.state.value = ready
        val viewModel = viewModel()

        viewModel.confirm(InstrumentEdit(card.id, "  ", InstrumentType.CREDIT_CARD, null, null, null))
        viewModel.confirm(InstrumentEdit(card.id, "Card", InstrumentType.CREDIT_CARD, null, 32, null))
        viewModel.confirm(InstrumentEdit("unknown", "Card", InstrumentType.CREDIT_CARD, null, null, null))

        assertTrue(pipeline.decided.isEmpty())
    }

    @Test
    fun mergingNotMineAndTakingItBack() = runTest {
        pipeline.state.value = ready
        val viewModel = viewModel()

        viewModel.merge(sameCard.id, card.id)
        viewModel.merge(card.id, card.id)
        viewModel.merge(card.id, "gone")
        viewModel.notMine(debit.id)
        viewModel.restore(parent.id)

        assertEquals(
            listOf(InstrumentChoice(sameCard, mergedInto = card.id), InstrumentChoice(debit, notMine = true)),
            pipeline.decided,
        )
        assertEquals(listOf(parent.id), pipeline.forgotten)
    }

    @Test
    fun suggestsTheSameCardFromAnotherSenderAndOffersOnlyFittingFunding() {
        val state = ready.toAccountsUiState() as AccountsUiState.Ready

        assertEquals(card, state.mergeSuggestion(sameCard.id))
        assertNull("a confirmed one isn't second-guessed", state.mergeSuggestion(account.id))
        assertEquals(listOf(account), state.fundingOptions(debit.id, InstrumentType.DEBIT_CARD))
        assertEquals(
            listOf(card.id, sameCard.id, account.id),
            state.fundingOptions(debit.id, InstrumentType.UPI_HANDLE).map { it.id }.sorted(),
        )
        assertTrue(state.fundingOptions(card.id, InstrumentType.CREDIT_CARD).isEmpty())
        assertEquals(sameCard.id, state.mergeOptions(card.id).first().id)
    }

    private fun instrument(id: String, type: InstrumentType, label: String, last4: String?) = Instrument(
        id = id,
        type = type,
        issuer = null,
        last4 = last4,
        label = label,
        fundedBy = null,
        statementDay = null,
        dueDay = null,
        confirmedByUser = false,
    )

    private fun txn(id: String, instrumentId: String, amount: Money, at: String, balance: Money? = null) = Transaction(
        id = id,
        instrumentId = instrumentId,
        kind = TxnKind.PURCHASE,
        amount = amount,
        direction = Direction.DEBIT,
        occurredAt = Instant.parse(at),
        merchantId = null,
        counterparty = null,
        categoryId = null,
        refNo = null,
        balanceAfter = balance,
        confidence = 1f,
        note = null,
    )
}
