package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.ledger.golden.INDIA
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * #243 QA-14: the same last 4 digits at two banks, or on an account and a credit card, are two
 * instruments. Ids stored before (`i-<last4>`) keep meaning what they meant. Fictional banks
 * (Zenora, Kestrel), made-up digits.
 */
class SharedLast4Test {

    private val zenora = Msg("z1", "2026-03-02 10:00:00", 400_00, last4 = "4417")
    private val kestrel = Msg(
        "k1",
        "2026-03-03 11:00:00",
        650_00,
        last4 = "4417",
        sender = "AX-KSTRBK-T",
        body = "Rs debited from Kestrel Bank A/c XX4417",
    )

    private fun resolve(registry: InstrumentRegistry, msg: Msg): InstrumentMatch {
        val captured = msg.captured()
        return registry.resolve(captured.message, captured.extraction)
    }

    @Test
    fun `the same last 4 at two banks are two instruments, and the first keeps the plain id`() {
        val registry = InstrumentRegistry(regions = INDIA)
        val first = resolve(registry, zenora)
        val second = resolve(registry, kestrel)

        assertEquals("i-4417", first.instrumentId)
        assertEquals("i-4417-kstrbk", second.instrumentId)
        assertEquals("each bank's later messages find its own", second, resolve(registry, kestrel.copy(id = "k2")))
        assertEquals(first, resolve(registry, zenora.copy(id = "z2")))
        assertEquals(2, registry.instruments.size)
    }

    @Test
    fun `two banks' payments with the same digits stay on their own accounts in the ledger`() {
        val ledger = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(
            listOf(
                zenora.captured(),
                kestrel.captured(),
                kestrel.copy(id = "k2", at = "2026-03-04 09:00:00").captured(),
            ),
        )
        val byInstrument = ledger.transactions.groupBy { it.instrumentId }.mapValues { it.value.size }
        assertEquals(mapOf("i-4417" to 1, "i-4417-kstrbk" to 2), byInstrument)
    }

    @Test
    fun `an account and a credit card with the same digits at one bank are two instruments`() {
        val registry = InstrumentRegistry(regions = INDIA)
        val account = registry.numbered("4417", InstrumentType.BANK_ACCOUNT, "KSTRBK")
        val card = registry.numbered("4417", InstrumentType.CREDIT_CARD, "KSTRBK")

        assertNotEquals(account.id, card.id)
        assertEquals("i-4417-kstrbk", card.id)
        assertEquals(InstrumentType.CREDIT_CARD, card.type)
        // A debit card draws on its account: the same instrument as before.
        assertEquals(account.id, registry.numbered("4417", InstrumentType.DEBIT_CARD, "KSTRBK").id)
        assertEquals(card.id, registry.numbered("4417", InstrumentType.CREDIT_CARD, "KSTRBK").id)
    }

    @Test
    fun `a guessed account still becomes the card its next message names`() {
        val registry = InstrumentRegistry(regions = INDIA)
        val guessed = registry.numbered("4417", InstrumentType.BANK_ACCOUNT, "KSTRBK", typeStated = false)
        val card = registry.numbered("4417", InstrumentType.CREDIT_CARD, "KSTRBK")
        assertEquals(guessed.id, card.id)
        assertEquals(InstrumentType.CREDIT_CARD, registry.instrument(guessed.id)?.type)
    }

    @Test
    fun `a confirmed instrument keeps its id, and another bank's same digits get their own`() {
        val confirmed = InstrumentNames.numbered("4417", InstrumentType.BANK_ACCOUNT, "ZENBNK", null)
            .copy(label = "Zenora salary", confirmedByUser = true)
        val registry =
            InstrumentRegistry(regions = INDIA, choices = InstrumentChoices(listOf(InstrumentChoice(confirmed))))

        // Kestrel's message comes first in this rebuild; the confirmed Zenora account keeps i-4417.
        assertEquals("i-4417-kstrbk", resolve(registry, kestrel).instrumentId)
        assertEquals("i-4417", resolve(registry, zenora).instrumentId)
        assertEquals("Zenora salary", registry.instrument("i-4417")?.label)
    }

    @Test
    fun `a merged-away id still goes where it was merged, and the other bank stays apart`() {
        val discovered = InstrumentNames.numbered("4417", InstrumentType.BANK_ACCOUNT, "ZENBNK", null)
        val target = InstrumentNames.numbered("9020", InstrumentType.BANK_ACCOUNT, "ZENBNK", null)
            .copy(label = "Zenora joint", confirmedByUser = true)
        val choices =
            InstrumentChoices(listOf(InstrumentChoice(target), InstrumentChoice(discovered, mergedInto = target.id)))
        val registry = InstrumentRegistry(regions = INDIA, choices = choices)

        assertEquals("i-4417-kstrbk", resolve(registry, kestrel).instrumentId)
        assertEquals(target.id, resolve(registry, zenora).instrumentId)
    }

    @Test
    fun `an app's notification with shared digits goes to the bank it names`() {
        val registry = InstrumentRegistry(regions = INDIA)
        resolve(registry, zenora)
        resolve(registry, kestrel)
        val app = Msg(
            "n1",
            "2026-03-05 12:00:00",
            120_00,
            last4 = "4417",
            source = SourceType.NOTIFICATION,
            sender = "com.example.payapp",
            body = "Paid ₹120 from Kestrel Bank A/c XX4417",
        )
        assertEquals("i-4417-kstrbk", resolve(registry, app).instrumentId)
    }

    @Test
    fun `an instrument first seen in a notification takes its bank from the first SMS`() {
        val registry = InstrumentRegistry(regions = INDIA)
        val app = Msg(
            "n1",
            "2026-03-01 12:00:00",
            120_00,
            last4 = "4417",
            direction = Direction.DEBIT,
            source = SourceType.NOTIFICATION,
            sender = "com.example.payapp",
            body = "Paid ₹120 from A/c XX4417",
        )
        assertEquals("i-4417", resolve(registry, app).instrumentId)
        assertEquals("i-4417", resolve(registry, zenora).instrumentId)
        assertEquals("ZENBNK", registry.instrument("i-4417")?.issuer)
        assertEquals("i-4417-kstrbk", resolve(registry, kestrel).instrumentId)
    }
}
