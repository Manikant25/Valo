package com.manikant.valo.domain.ledger.golden

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Golden-file tests against generator v1 (`evals/fixtures/v1`, 12 months) and v0
 * (`evals/fixtures`, 90 days): every persona's inbox, read as a perfect extractor would read it,
 * must reconcile to the ground-truth ledger: the same transactions (duplicates merged, nothing
 * merged wrongly), kinds, instruments, links, card cycle payments and monthly money leaving the
 * money map.
 *
 * On v1 the inbox also runs together with the monthly statements of every account, card and BNPL
 * account (`inbox+statements`): each line must land on the transaction its messages describe, or
 * become one of its own with the right kind (statement-only fees, finance charges, BNPL spends,
 * refunds and repayments).
 *
 * Two modes:
 * - `truth`: every extracted field, kind included, is the ground truth;
 * - `blind`: the extractor can't tell a move between own instruments from spending, so internal
 *   transfers, bill payments, top-ups and ATM withdrawals arrive as plain purchases and income,
 *   and the ledger must recognise them from structure alone. This is the G2 measurement.
 */
@RunWith(Parameterized::class)
class GoldenLedgerTest(
    private val version: String,
    private val persona: String,
    private val mode: String,
    private val sources: String,
) {
    private val root = PersonaFixture.fixturesDir(version.takeUnless { it == V0 })

    private val fixture = PersonaFixture.load(persona, root)

    private val comparison: GoldenComparison by lazy { reconcile() }

    private fun reconcile(): GoldenComparison {
        val kindOf: (TxnKind, Direction) -> TxnKind = if (mode == BLIND) ::blind else { kind, _ -> kind }
        val statements = if (sources == WITH_STATEMENTS) FixtureStatements.load(persona, root) else emptyList()
        val reconciled = FixtureLedger.reconcile(fixture, statements, kindOf)
        assertEquals("rejected statements", emptyList<String>(), reconciled.ledger.rejectedStatements)
        return GoldenComparison(reconciled)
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
            "G2 $version/$persona/$mode/$sources: internal transfers ${rate(transfers)}, " +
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
        private const val INBOX = "inbox"
        private const val WITH_STATEMENTS = "inbox+statements"

        /** Generator v0 lives in `evals/fixtures` itself; later versions in `evals/fixtures/<version>`. */
        private const val V0 = "v0"
        private val VERSIONS = listOf("v1", V0)
        private const val TRANSFER_TARGET = 99
        private const val DUPLICATE_TARGET = 98

        private val OWN_MOVES =
            setOf(TxnKind.INTERNAL_TRANSFER, TxnKind.CARD_BILL_PAYMENT, TxnKind.TOPUP, TxnKind.ATM_WITHDRAWAL)

        @JvmStatic
        @Parameterized.Parameters(name = "{0} {1} {2} {3}")
        fun cases(): List<Array<String>> = VERSIONS.flatMap { version ->
            val sources = if (version == V0) listOf(INBOX) else listOf(INBOX, WITH_STATEMENTS)
            PersonaFixture.PERSONAS.flatMap { persona ->
                listOf("truth", BLIND).flatMap { mode -> sources.map { arrayOf(version, persona, mode, it) } }
            }
        }

        /** What an extractor that can't see the money map would say. */
        private fun blind(kind: TxnKind, direction: Direction): TxnKind = when {
            kind !in OWN_MOVES -> kind
            direction == Direction.DEBIT -> TxnKind.PURCHASE
            else -> TxnKind.INCOME
        }
    }
}
