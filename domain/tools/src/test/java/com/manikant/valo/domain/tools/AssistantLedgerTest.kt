package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.BalanceAnchor
import com.manikant.valo.domain.ledger.ReconciledLedger
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantLedgerTest {

    private val zone = TimeZone.of("Asia/Kolkata")

    private val account = DecemberLedger.account
    private val card = DecemberLedger.instrument("card", InstrumentType.CREDIT_CARD, "Card").copy(last4 = "9876")

    private fun bill(id: String, on: String) = DecemberLedger.txn(
        id,
        on,
        account,
        TxnKind.PURCHASE,
        DecemberLedger.rupees(1_400),
        counterparty = "CITY POWER BOARD",
    )

    @Test
    fun `merchants and categories are resolved, and payees named as the resolver settled`() {
        val reconciled = ReconciledLedger(
            instruments = listOf(account),
            transactions = listOf(bill("a", "2026-10-12"), bill("b", "2026-11-12")),
            sources = emptyList(),
            links = emptyList(),
            cycles = emptyList(),
            rejectedStatements = emptyList(),
            printedCounterparties = mapOf("a" to listOf("CITY POWER BOARD"), "b" to listOf("CITY POWER BOARD")),
        )
        val rules = listOf(Rule("r1", "city power board", "bills_utilities", null))
        val resolved = AssistantLedger.resolve(reconciled, ActiveRegions.NONE, rules, zone)
        assertEquals(listOf("bills_utilities", "bills_utilities"), resolved.ledger.transactions.map { it.categoryId })
        val merchantId = checkNotNull(resolved.ledger.transactions.first().merchantId)
        assertEquals(mapOf(merchantId to "City Power Board"), resolved.payeeNames)
    }

    @Test
    fun `a merchant id stored before printings joined two merchants still filters to them`() {
        fun paid(id: String, on: String, vararg printed: String) =
            bill(id, on).copy(counterparty = printed.first()) to printed.toList()
        fun reconciled(vararg txns: Pair<Transaction, List<String>>) = ReconciledLedger(
            instruments = listOf(account),
            transactions = txns.map { it.first },
            sources = emptyList(),
            links = emptyList(),
            cycles = emptyList(),
            rejectedStatements = emptyList(),
            printedCounterparties = txns.associate { it.first.id to it.second },
        )
        val first = paid("a", "2026-10-12", "power.board@kestrel")
        val second = paid("b", "2026-11-12", "CITY POWER BOARD")
        val apart = AssistantLedger.resolve(reconciled(first, second), ActiveRegions.NONE, emptyList(), zone)
        // A stored filter (a chat's tool run, a saved filter) kept the second merchant's id.
        val stored = checkNotNull(apart.ledger.transactions.last().merchantId)
        assertEquals("k-citypowerboard", stored)

        val joined = AssistantLedger.resolve(
            reconciled(first, second, paid("c", "2026-12-12", "CITY POWER BOARD", "power.board@kestrel")),
            ActiveRegions.NONE,
            emptyList(),
            zone,
        )
        assertEquals(setOf("k-powerboard"), joined.ledger.transactions.map { it.merchantId }.toSet())
        val tools = AssistantLedger.toolLedger(
            snapshot = DecemberLedger.snapshot.copy(transactions = joined.ledger.transactions),
            today = DecemberLedger.today,
            style = NumberingStyle.Indian,
            payeeNames = joined.payeeNames,
            merchantAliases = joined.merchantAliases,
        )
        val kept = ToolScope(tools).filtered(ToolFilter(merchants = listOf(stored))).transactions
        assertEquals(listOf("a", "b", "c"), kept.map { it.id })
    }

    @Test
    fun `a merchant whose payments carry different names takes the most frequent`() {
        val txns = listOf("a", "b", "c").map { bill(it, "2026-11-12").copy(merchantId = "k-cpb") }
        val names = mapOf("a" to "City Power Board", "b" to "City Power Board", "c" to "CITY POWER")
        assertEquals(mapOf("k-cpb" to "City Power Board"), AssistantLedger.payeeNames(txns, names))
    }

    @Test
    fun `liabilities are anchored at their first statement, as owed, skipping rejected ones and accounts`() {
        fun statement(id: String, start: String, opening: Long, last4: String? = "9876", instrumentId: String? = null) =
            Statement(
                id = id,
                instrumentLast4 = last4,
                periodStart = LocalDate.parse(start),
                periodEnd = LocalDate.parse(start).let { LocalDate(it.year, it.month, 28) },
                openingBalance = DecemberLedger.rupees(opening),
                closingBalance = DecemberLedger.rupees(opening),
                lines = emptyList(),
                instrumentId = instrumentId,
            )
        val anchors = AssistantLedger.owedAnchors(
            statements = listOf(
                statement("bad", "2026-09-01", -9_999),
                statement("nov", "2026-11-01", -2_000),
                statement("oct", "2026-10-01", -1_240),
                statement("acct", "2026-10-01", 50_000, last4 = null, instrumentId = account.id),
            ),
            instruments = listOf(account, card),
            rejected = setOf("bad"),
        )
        assertEquals(listOf(BalanceAnchor("card", LocalDate(2026, 10, 1), DecemberLedger.rupees(1_240))), anchors)
    }

    @Test
    fun `the tools' ledger carries the payee names`() {
        val ledger = AssistantLedger.toolLedger(
            DecemberLedger.snapshot,
            DecemberLedger.today,
            NumberingStyle.Indian,
            payeeNames = mapOf("k-cpb" to "City Power Board"),
        )
        assertEquals("City Power Board", ledger.names["k-cpb"])
    }
}
