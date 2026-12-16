package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The user's confirmations, merges and "not mine" applied while the ledger is rebuilt. */
class InstrumentChoicesTest {

    /** A transfer from the Zenora account to an account at Kestrel, both legs reported. */
    private val sent =
        Msg("out", "2026-01-24 10:16:00", 15_400_00, merchant = "priya.2218@zenora", ref = "602410691022")
    private val received = Msg(
        "in",
        "2026-01-24 10:16:30",
        15_400_00,
        direction = Direction.CREDIT,
        kind = TxnKind.INCOME,
        last4 = "8367",
        merchant = "PRIYA NAIR",
        ref = "602410691022",
        sender = "VM-KSTRBK-T",
        body = "Rs credited to Kestrel Bank A/c XX8367",
    )

    @Test
    fun `a transfer to an account that is not the user's is money leaving the map`() {
        val before = rebuild(sent, received)
        assertEquals(listOf(TxnKind.INTERNAL_TRANSFER, TxnKind.INTERNAL_TRANSFER), before.transactions.map { it.kind })

        val after =
            rebuild(sent, received, choices = listOf(InstrumentChoice(discovered(before, "i-8367"), notMine = true)))

        assertEquals("only the user's own debit is left", listOf("i-8744"), after.transactions.map { it.instrumentId })
        assertEquals(TxnKind.PURCHASE, after.transactions.single().kind)
        assertTrue(after.links.isEmpty())
        assertEquals(listOf("i-8744"), after.instruments.map { it.id })
    }

    @Test
    fun `two instruments merged into one become one, and their duplicate messages one transaction`() {
        val sms = Msg("sms", "2026-01-22 19:01:56", 6_210_00, merchant = "tiffintrail.pay@zenora", ref = "602219941533")
        val other = sms.copy(id = "other", at = "2026-01-22 19:02:10", last4 = "1111", sender = "VM-ZENORA-S")
        val before = rebuild(sms, other)
        assertEquals(2, before.transactions.size)

        val merged = InstrumentChoice(discovered(before, "i-1111"), mergedInto = "i-8744")
        val after = rebuild(sms, other, choices = listOf(merged))

        val txn = after.transactions.single()
        assertEquals("i-8744", txn.instrumentId)
        assertEquals(setOf("sms", "other"), after.sources.map { it.rawRef }.toSet())
        assertEquals(listOf("i-8744"), after.instruments.map { it.id })
    }

    @Test
    fun `a confirmed label and type survive the rebuild and change what the ledger reads`() {
        val credit = Msg("c", "2026-02-05 18:44:14", 2_000_00, direction = Direction.CREDIT, kind = TxnKind.INCOME)
        assertEquals(TxnKind.INCOME, rebuild(credit).transactions.single().kind)

        val card = discovered(rebuild(credit), "i-8744").copy(
            type = InstrumentType.CREDIT_CARD,
            label = "Travel card",
            confirmedByUser = true,
        )
        val after = rebuild(credit, choices = listOf(InstrumentChoice(card)))

        assertEquals(listOf(card), after.instruments)
        assertEquals(
            "a payee-less credit to a card pays its bill",
            TxnKind.CARD_BILL_PAYMENT,
            after.transactions.single().kind,
        )
    }

    @Test
    fun `funding the user set is kept, and funding of a merged instrument follows the merge`() {
        val handle = instrument("i-upi-me@zenora", InstrumentType.UPI_HANDLE, label = "me@zenora")
            .copy(fundedBy = "i-1111", confirmedByUser = true)
        val merged = InstrumentChoice(instrument("i-1111", InstrumentType.BANK_ACCOUNT, "1111"), mergedInto = "i-8744")
        val registry = InstrumentRegistry(choices = InstrumentChoices(listOf(InstrumentChoice(handle), merged)))
        Reconciler(registry).reconcile(listOf(Msg("m", "2026-01-02 10:00:00", 100_00).captured()))

        registry.inferFundedBy(handle.id, "i-8744")
        assertEquals("i-8744", registry.instrument(handle.id)!!.fundedBy)
        assertEquals("me@zenora", registry.instrument(handle.id)!!.label)
        assertEquals("i-8744", registry.instrument("i-1111")!!.id)
    }

    @Test
    fun `card cycles and statements of an instrument that is not the user's are left out`() {
        val spend = cardSms("spend", "2026-01-10 13:00:00", 2_000_00, "BAZAARLY*BLR")
        val card = discovered(rebuild(spend), "i-8148")
        val cycle = CardCycle("i-8148", LocalDate(2026, 1, 20), LocalDate(2026, 2, 9), inr(2_000_00), null, inr(0))
        val registry = InstrumentRegistry(choices = InstrumentChoices(listOf(InstrumentChoice(card, notMine = true))))

        val ledger = Reconciler(registry).reconcile(listOf(spend.captured()), cycles = listOf(cycle))

        assertTrue(ledger.transactions.isEmpty())
        assertTrue(ledger.cycles.isEmpty())
        assertTrue(ledger.instruments.isEmpty())
        assertNull(registry.instrument("i-8148"))
        assertTrue("still recognised, so its next message is left out too", registry.choices.isNotMine("i-8148"))
    }

    @Test
    fun `a merge chain resolves to its end, and a loop never hangs`() {
        val a = InstrumentChoice(instrument("a", InstrumentType.BANK_ACCOUNT), mergedInto = "b")
        val b = InstrumentChoice(instrument("b", InstrumentType.BANK_ACCOUNT), mergedInto = "c")
        val c = InstrumentChoice(instrument("c", InstrumentType.BANK_ACCOUNT), notMine = true)
        val chain = InstrumentChoices(listOf(a, b, c))
        assertEquals("c", chain.canonicalId("a"))
        assertTrue(chain.isNotMine("a"))
        assertEquals(listOf("a", "b"), chain.mergedInto("c"))

        val loop = InstrumentChoices(listOf(a, b.copy(mergedInto = "a")))
        assertEquals("b", loop.canonicalId("a"))
        assertFalse(loop.isNotMine("a"))
    }

    @Test
    fun `without choices the ledger is exactly what discovery gives`() {
        val plain = rebuild(sent, received)
        val empty = rebuild(sent, received, choices = emptyList())
        assertEquals(plain, empty)
        assertTrue(plain.instruments.none { it.confirmedByUser })
    }

    private fun rebuild(vararg messages: Msg, choices: List<InstrumentChoice> = emptyList()): ReconciledLedger =
        Reconciler(InstrumentRegistry(choices = InstrumentChoices(choices))).reconcile(messages.map { it.captured() })

    private fun discovered(ledger: ReconciledLedger, id: String): Instrument = ledger.instruments.single { it.id == id }

    private fun instrument(id: String, type: InstrumentType, last4: String? = null, label: String = id) = Instrument(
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
}
