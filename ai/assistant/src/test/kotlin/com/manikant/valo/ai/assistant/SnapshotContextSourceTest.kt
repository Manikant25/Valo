package com.manikant.valo.ai.assistant

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotContextSourceTest {

    private val today = LocalDate(2026, 12, 19)
    private val zone = TimeZone.of("Asia/Kolkata")
    private val account = Instrument("acct", InstrumentType.BANK_ACCOUNT, null, null, "Savings", null, null, null, true)

    private fun groceries(id: String, rupees: Long) = Transaction(
        id = id,
        instrumentId = "acct",
        kind = TxnKind.PURCHASE,
        amount = Money.ofMajor(rupees, Currency.INR),
        direction = Direction.DEBIT,
        occurredAt = LocalDate(2026, 12, 5).atStartOfDayIn(zone),
        merchantId = "freshmart",
        counterparty = null,
        categoryId = "groceries",
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )

    private val snapshot = LedgerSnapshot(
        instruments = listOf(account),
        transactions = listOf(groceries("g1", 2_500)),
        links = emptyList(),
        homeCurrency = Currency.INR,
        zone = zone,
    )

    private fun ledger(snapshot: LedgerSnapshot = this.snapshot, today: LocalDate = this.today) =
        ToolLedger(snapshot, today, NumberingStyle.Indian)

    @Test
    fun `the context carries today, the money snapshot and the examples`() = runTest {
        val context = SnapshotContextSource().contextFor("How much did I spend?", ledger())
        assertEquals(today, context.today)
        val text = checkNotNull(context.snapshot)
        assertTrue(text, text.startsWith("Spent this_month (1 Dec – 19 Dec): ₹2,500 in 1 transaction"))
        assertEquals(TurnContextSource.BASIC_EXAMPLES, context.examples)
    }

    @Test
    fun `the snapshot is kept until the ledger changes`() = runTest {
        val source = SnapshotContextSource()
        val first = source.contextFor("a", ledger()).snapshot
        // The same ledger, read again for the next question: nothing is rebuilt.
        assertSame(first, source.contextFor("b", ledger()).snapshot)

        val changed = snapshot.copy(transactions = snapshot.transactions + groceries("g2", 1_000))
        val rebuilt = checkNotNull(source.contextFor("c", ledger(changed)).snapshot)
        assertTrue(rebuilt, "₹3,500 in 2 transactions" in rebuilt)
    }

    @Test
    fun `a new day rebuilds the snapshot`() = runTest {
        val source = SnapshotContextSource()
        val first = source.contextFor("a", ledger()).snapshot
        val tomorrow = source.contextFor("b", ledger(today = LocalDate(2026, 12, 20))).snapshot
        assertNotSame(first, tomorrow)
        assertTrue(checkNotNull(tomorrow), "(1 Dec – 20 Dec)" in tomorrow)
    }

    @Test
    fun `the context carries the notes that share a word with the question`() = runTest {
        val notes = NoteSource { listOf("Gym is a yearly plan", "8,000 to Ramesh is rent") }
        val source = SnapshotContextSource(notes = notes)
        assertEquals(listOf("8,000 to Ramesh is rent"), source.contextFor("Rent this month?", ledger()).notes)
        assertEquals(emptyList<String>(), source.contextFor("How much did I spend?", ledger()).notes)
    }
}
