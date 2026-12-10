package com.manikant.valo.domain.ledger.golden

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.InstrumentRegistry
import com.manikant.valo.domain.ledger.MessageHints
import com.manikant.valo.domain.ledger.Reconciler
import com.manikant.valo.domain.ledger.key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Golden-file tests against generator v1 (`evals/fixtures/v1`, 12 months) and v0
 * (`evals/fixtures`, 90 days): every persona's inbox, read as a perfect extractor would read it,
 * must reconcile to the ground-truth ledger: the same
 * transactions (duplicates merged, nothing merged wrongly), kinds, instruments, links, card
 * cycle payments and monthly money leaving the money map.
 *
 * Two modes:
 * - `truth`: every extracted field, kind included, is the ground truth;
 * - `blind`: the extractor can't tell a move between own instruments from spending, so internal
 *   transfers, bill payments, top-ups and ATM withdrawals arrive as plain purchases and income,
 *   and the ledger must recognise them from structure alone. This is the G2 measurement.
 */
@RunWith(Parameterized::class)
class GoldenLedgerTest(private val version: String, private val persona: String, private val mode: String) {

    private val fixture = PersonaFixture.load(persona, PersonaFixture.fixturesDir(version.takeUnless { it == V0 }))

    private val comparison: GoldenComparison by lazy { reconcile() }

    private fun reconcile(): GoldenComparison {
        val registry = InstrumentRegistry()
        val cycleIds = mutableMapOf<String, String>()
        val cycles = fixture.messages.filter { it.messageClass == "statement" }.map { message ->
            val truth = fixture.cycles.first { it.id == message.relatedIds.single() }
            val last4 = fixture.instruments.first { it.id == truth.instrumentId }.last4!!
            val card = registry.numbered(last4, InstrumentType.CREDIT_CARD, MessageHints.issuerCode(message.sender))
            CardCycle(
                instrumentId = card.id,
                statementDate = truth.statementDate,
                dueDate = truth.dueDate,
                totalDue = truth.totalDue,
                minDue = truth.minDue,
                paid = Money.zero(truth.paid.currency),
            ).also { cycleIds[it.key] = truth.id }
        }
        val kindOf: (TxnKind, Direction) -> TxnKind = if (mode == BLIND) ::blind else { kind, _ -> kind }
        val captured = fixture.messages.filter { it.isTransaction }.map { it.captured(kindOf) }
        val ledger = Reconciler(registry).reconcile(captured, cycles = cycles)
        return GoldenComparison(fixture, ledger, cycleIds)
    }

    @Test
    fun `duplicates merge and nothing merges wrongly`() {
        assertNoErrors(comparison.mergeErrors())
    }

    @Test
    fun `kinds, amounts and instruments match the truth`() {
        assertNoErrors(comparison.fieldErrors())
    }

    @Test
    fun `transfer pairs, refunds, reversals and bill payments are linked`() {
        val expected = comparison.expectedLinks()
        val actual = comparison.actualLinks()
        assertEquals("missing links", emptySet<String>(), expected - actual)
        assertEquals("extra links", emptySet<String>(), actual - expected)
        assertNoErrors(comparison.ambiguousRefundErrors())
    }

    @Test
    fun `instruments are discovered unconfirmed, with their funding`() {
        assertNoErrors(comparison.instrumentErrors())
    }

    @Test
    fun `card cycles show what was paid`() {
        assertNoErrors(comparison.cycleErrors())
    }

    @Test
    fun `monthly money leaving the money map matches`() {
        val (expected, actual) = comparison.outflowByMonth()
        assertEquals(expected, actual)
    }

    @Test
    fun `G2 recognition and merge rates`() {
        val transfers = comparison.recognition(setOf(TxnKind.INTERNAL_TRANSFER))
        val ownMoves = comparison.recognition(OWN_MOVES)
        val duplicates = comparison.duplicateMerging()
        println(
            "G2 $version/$persona/$mode: internal transfers ${rate(transfers)}, " +
                "all own-instrument moves ${rate(ownMoves)}, duplicates merged ${rate(duplicates)}",
        )
        assertTrue("internal transfers ${rate(transfers)}", transfers.first * 100 >= transfers.second * TRANSFER_TARGET)
        assertTrue("duplicates ${rate(duplicates)}", duplicates.first * 100 >= duplicates.second * DUPLICATE_TARGET)
    }

    private fun assertNoErrors(errors: List<String>) {
        assertTrue("${errors.size} mismatches:\n" + errors.joinToString("\n"), errors.isEmpty())
    }

    private fun rate(counts: Pair<Int, Int>) = "${counts.first}/${counts.second}"

    companion object {
        private const val BLIND = "blind"

        /** Generator v0 lives in `evals/fixtures` itself; later versions in `evals/fixtures/<version>`. */
        private const val V0 = "v0"
        private val VERSIONS = listOf("v1", V0)
        private const val TRANSFER_TARGET = 99
        private const val DUPLICATE_TARGET = 98

        private val OWN_MOVES =
            setOf(TxnKind.INTERNAL_TRANSFER, TxnKind.CARD_BILL_PAYMENT, TxnKind.TOPUP, TxnKind.ATM_WITHDRAWAL)

        @JvmStatic
        @Parameterized.Parameters(name = "{0} {1} {2}")
        fun cases(): List<Array<String>> = VERSIONS.flatMap { version ->
            PersonaFixture.PERSONAS.flatMap { listOf(arrayOf(version, it, "truth"), arrayOf(version, it, BLIND)) }
        }

        /** What an extractor that can't see the money map would say. */
        private fun blind(kind: TxnKind, direction: Direction): TxnKind = when {
            kind !in OWN_MOVES -> kind
            direction == Direction.DEBIT -> TxnKind.PURCHASE
            else -> TxnKind.INCOME
        }
    }
}
