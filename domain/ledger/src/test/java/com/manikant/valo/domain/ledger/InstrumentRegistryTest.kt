package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.SourceType
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstrumentRegistryTest {

    private fun resolve(registry: InstrumentRegistry, msg: Msg): InstrumentMatch {
        val captured = msg.captured()
        return registry.resolve(captured.message, captured.extraction)
    }

    @Test
    fun `an account is discovered from its last four digits and its sender, unconfirmed`() {
        val registry = InstrumentRegistry()
        val first = resolve(registry, Msg("m1", "2026-01-02 10:00:00", 100_00))
        val again = resolve(registry, Msg("m2", "2026-01-09 18:30:00", 250_00, sender = "JD-ZENBNK"))

        assertEquals(first, again)
        val evidence = registry.evidence(first.instrumentId!!)!!
        assertEquals(InstrumentType.BANK_ACCOUNT, evidence.instrument.type)
        assertEquals("8744", evidence.instrument.last4)
        assertEquals("ZENBNK", evidence.instrument.issuer)
        assertFalse(evidence.instrument.confirmedByUser)
        assertEquals(2, evidence.messageCount)
        assertEquals(listOf("ZENBNK"), evidence.senders)
        assertEquals(ist("2026-01-02 10:00:00"), evidence.firstSeen)
        assertEquals(ist("2026-01-09 18:30:00"), evidence.lastSeen)
    }

    @Test
    fun `the words in the message say whether a number is a card`() {
        val registry = InstrumentRegistry()
        val card = resolve(registry, cardSms("m1", "2026-01-02 10:00:00", 500_00, "HIGHWAYFUELS*BLR"))
        assertEquals(InstrumentType.CREDIT_CARD, card.type)
        assertEquals("i-8148", card.instrumentId)
    }

    @Test
    fun `a card named as the payee does not make an account debit a card debit`() {
        val registry = InstrumentRegistry()
        val match = resolve(
            registry,
            notification("m1", "2026-01-22 19:01:29", 6210_00, "Zenora Bank A/c", "Amberline Bank Credit Card"),
        )
        assertNull("no number printed, so only the type is known", match.instrumentId)
        assertEquals(InstrumentType.BANK_ACCOUNT, match.type)
    }

    @Test
    fun `UPI Lite and BNPL accounts are discovered from app notifications`() {
        val registry = InstrumentRegistry()
        val lite = resolve(registry, notification("m1", "2026-01-01 10:21:24", 70_00, "UPI Lite", "Udupi Tiffin House"))
        val bnpl = resolve(
            registry,
            Msg(
                "m2",
                "2026-01-01 12:59:39",
                911_00,
                last4 = null,
                merchant = "QuickBasket",
                source = SourceType.NOTIFICATION,
                sender = "LaterLane",
                body = "LaterLane: ₹911 paid at QuickBasket on 1 Jan. Your bill so far: ₹2,151",
            ),
        )
        assertEquals(InstrumentType.UPI_LITE, registry.instrument(lite.instrumentId!!)!!.type)
        assertEquals("i-bnpl-laterlane", bnpl.instrumentId)
        assertEquals(InstrumentType.BNPL, bnpl.type)
    }

    @Test
    fun `an app named by its package resolves to the same provider as its name`() {
        val registry = InstrumentRegistry()
        val byName = resolve(registry, notification("m1", "2026-01-01 10:00:00", 70_00, "UPI Lite", "Cafe"))
        val byPackage = resolve(
            registry,
            notification("m2", "2026-01-02 10:00:00", 90_00, "UPI Lite", "Cafe").copy(sender = "com.paykite.app"),
        )
        assertEquals(byName.instrumentId, byPackage.instrumentId)
    }

    @Test
    fun `a debit card is funded by its issuer's only account`() {
        val registry = InstrumentRegistry()
        resolve(registry, Msg("m1", "2026-01-02 10:00:00", 100_00))
        resolve(
            registry,
            Msg("m2", "2026-01-03 10:00:00", 100_00, last4 = "8440", body = "spent on Zenora Debit Card XX8440"),
        )
        registry.inferDebitCardFunding()
        assertEquals("i-8744", registry.instrument("i-8440")!!.fundedBy)
    }

    @Test
    fun `a debit card stays unfunded when its issuer holds two of the user's accounts`() {
        val registry = InstrumentRegistry()
        resolve(registry, Msg("m1", "2026-01-02 10:00:00", 100_00))
        resolve(registry, Msg("m2", "2026-01-02 11:00:00", 100_00, last4 = "1111"))
        resolve(registry, Msg("m3", "2026-01-03 10:00:00", 100_00, last4 = "8440", body = "Zenora Debit Card XX8440"))
        registry.inferDebitCardFunding()
        assertNull(registry.instrument("i-8440")!!.fundedBy)
    }

    @Test
    fun `a notification that prints no number resolves to the account of the bank it names`() {
        val registry = InstrumentRegistry()
        registry.numbered("8535", InstrumentType.BANK_ACCOUNT, "KSTRBK")
        registry.numbered("2158", InstrumentType.BANK_ACCOUNT, "TIDEBK")
        val match =
            resolve(registry, notification("m1", "2026-01-06 10:32:20", 1_240_00, "Kestrel Bank A/c", "LaterLane"))
        assertEquals("i-8535", match.instrumentId)
    }

    @Test
    fun `an app's name and its SMS sender code are one provider`() {
        val registry = InstrumentRegistry()
        val app = resolve(
            registry,
            Msg(
                "m1",
                "2026-01-03 17:00:00",
                100_00,
                direction = Direction.CREDIT,
                last4 = null,
                source = SourceType.NOTIFICATION,
                sender = "Pocketly",
                body = "₹100 added to your Pocketly Wallet",
            ),
        )
        val sms = resolve(
            registry,
            Msg(
                "m2",
                "2026-01-03 17:13:36",
                20_00,
                last4 = null,
                merchant = "City Metro Rail",
                sender = "BZ-PCKTLY-T",
                body = "Rs.20.00 paid to City Metro Rail from your Pocketly Wallet on 03-Jan-26",
            ),
        )
        assertEquals(app.instrumentId, sms.instrumentId)
        assertEquals(InstrumentType.WALLET, sms.type)
    }

    @Test
    fun `confirming labels the instrument and takes it off the confirm list`() {
        val registry = InstrumentRegistry()
        val id = resolve(registry, Msg("m1", "2026-01-02 10:00:00", 100_00)).instrumentId!!
        assertEquals(listOf(id), registry.awaitingConfirmation().map { it.instrument.id })

        val confirmed = registry.confirm(id, "Zenora Salary")
        assertTrue(confirmed.confirmedByUser)
        assertEquals("Zenora Salary", registry.instrument(id)!!.label)
        assertTrue(registry.awaitingConfirmation().isEmpty())
    }

    @Test
    fun `inferred funding never overrides what the user confirmed`() {
        val lite = Instrument(
            id = "lite", type = InstrumentType.UPI_LITE, issuer = "PayKite", last4 = null, label = "My Lite",
            fundedBy = null, statementDay = null, dueDay = null, confirmedByUser = true,
        )
        val registry = InstrumentRegistry(known = listOf(lite))
        resolve(registry, Msg("m1", "2026-01-02 10:00:00", 100_00))
        registry.inferFundedBy("lite", "i-8744")
        assertNull(registry.instrument("lite")!!.fundedBy)
        assertEquals(
            "a known UPI Lite is found by its provider",
            "lite",
            registry.provided(InstrumentType.UPI_LITE, "paykite").id,
        )
    }

    @Test
    fun `a card's statement and due days come from its latest cycle`() {
        val registry = InstrumentRegistry()
        val card = registry.numbered("8148", InstrumentType.CREDIT_CARD, "KSTRBK")
        val cycle = { statement: LocalDate, due: LocalDate ->
            CardCycle(card.id, statement, due, totalDue = null, minDue = null, paid = inr(0))
        }
        registry.inferCycleDays(
            listOf(
                cycle(LocalDate(2026, 1, 18), LocalDate(2026, 2, 7)),
                cycle(LocalDate(2026, 2, 18), LocalDate(2026, 3, 10)),
            ),
        )
        assertEquals(18, registry.instrument(card.id)!!.statementDay)
        assertEquals(10, registry.instrument(card.id)!!.dueDay)
    }
}
