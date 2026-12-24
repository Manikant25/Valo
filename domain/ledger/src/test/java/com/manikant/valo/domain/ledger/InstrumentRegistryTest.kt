package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.ledger.golden.INDIA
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
        val registry = InstrumentRegistry(regions = INDIA)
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
        val registry = InstrumentRegistry(regions = INDIA)
        val card = resolve(registry, cardSms("m1", "2026-01-02 10:00:00", 500_00, "HIGHWAYFUELS*BLR"))
        assertEquals(InstrumentType.CREDIT_CARD, card.type)
        assertEquals("i-8148", card.instrumentId)
    }

    @Test
    fun `a card named as the payee does not make an account debit a card debit`() {
        val registry = InstrumentRegistry(regions = INDIA)
        val match = resolve(
            registry,
            notification("m1", "2026-01-22 19:01:29", 6210_00, "Zenora Bank A/c", "Amberline Bank Credit Card"),
        )
        assertNull("no number printed, so only the type is known", match.instrumentId)
        assertEquals(InstrumentType.BANK_ACCOUNT, match.type)
    }

    @Test
    fun `UPI Lite and BNPL accounts are discovered from app notifications`() {
        val registry = InstrumentRegistry(regions = INDIA)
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
        val registry = InstrumentRegistry(regions = INDIA)
        val byName = resolve(registry, notification("m1", "2026-01-01 10:00:00", 70_00, "UPI Lite", "Cafe"))
        val byPackage = resolve(
            registry,
            notification("m2", "2026-01-02 10:00:00", 90_00, "UPI Lite", "Cafe").copy(sender = "com.paykite.app"),
        )
        assertEquals(byName.instrumentId, byPackage.instrumentId)
    }

    @Test
    fun `a debit card is funded by its issuer's only account`() {
        val registry = InstrumentRegistry(regions = INDIA)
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
        val registry = InstrumentRegistry(regions = INDIA)
        resolve(registry, Msg("m1", "2026-01-02 10:00:00", 100_00))
        resolve(registry, Msg("m2", "2026-01-02 11:00:00", 100_00, last4 = "1111"))
        resolve(registry, Msg("m3", "2026-01-03 10:00:00", 100_00, last4 = "8440", body = "Zenora Debit Card XX8440"))
        registry.inferDebitCardFunding()
        assertNull(registry.instrument("i-8440")!!.fundedBy)
    }

    @Test
    fun `a notification that prints no number resolves to the account of the bank it names`() {
        val registry = InstrumentRegistry(regions = INDIA)
        registry.numbered("8535", InstrumentType.BANK_ACCOUNT, "KSTRBK")
        registry.numbered("2158", InstrumentType.BANK_ACCOUNT, "TIDEBK")
        val match =
            resolve(registry, notification("m1", "2026-01-06 10:32:20", 1_240_00, "Kestrel Bank A/c", "LaterLane"))
        assertEquals("i-8535", match.instrumentId)
    }

    @Test
    fun `an app's name and its SMS sender code are one provider`() {
        val registry = InstrumentRegistry(regions = INDIA)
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
    fun `a known bank's instruments get its name and the label people use`() {
        val registry = InstrumentRegistry(regions = INDIA)
        val messages = listOf(
            hdfc("m1", 5521, "Sent Rs.139.00\nFrom HDFC Bank A/C *5521\nTo TIFFIN TRAIL"),
            hdfc("m2", 4417, "Spent Rs.2477 On HDFC Bank Card 4417 At QUICKBASKET On 2026-03-10:10:00:00.Not You?"),
            hdfc("m3", 4417, PAYMENT_CREDITED),
            Msg(
                "m4",
                "2026-03-10 11:00:00",
                450_00,
                last4 = "7730",
                sender = "JX-AXISBK-S",
                body = "Spent INR 450 using Axis Bank Credit Card no. XX7730",
            ),
            Msg("m5", "2026-03-10 12:00:00", 100_00),
        )

        val ids = messages.map { resolve(registry, it).instrumentId!! }

        assertEquals(
            listOf(
                Triple(InstrumentType.BANK_ACCOUNT, "HDFC Bank", "HDFC Bank ••5521"),
                Triple(InstrumentType.CREDIT_CARD, "HDFC Bank", "HDFC Card ••4417"),
                Triple(InstrumentType.CREDIT_CARD, "HDFC Bank", "HDFC Card ••4417"),
                Triple(InstrumentType.CREDIT_CARD, "Axis Bank", "Axis Card ••7730"),
                Triple(InstrumentType.BANK_ACCOUNT, "ZENBNK", "ZENBNK A/c ••8744"),
            ),
            ids.map { id -> registry.instrument(id)!!.let { Triple(it.type, it.issuer, it.label) } },
        )
        assertEquals(listOf("HDFCBK"), registry.evidence(ids[1])!!.senders)
    }

    @Test
    fun `HDFC's card wording names a card even without the words credit card`() {
        assertEquals(
            InstrumentType.CREDIT_CARD,
            resolve(InstrumentRegistry(regions = INDIA), hdfc("m1", 4417, PAYMENT_CREDITED)).type,
        )
        val spent = hdfc("m2", 6120, "Rs.99 spent on HDFC Bank Card x6120 at STREAMLY on 2026-03-11:10:00:00.Not U?")
        assertEquals(InstrumentType.CREDIT_CARD, resolve(InstrumentRegistry(regions = INDIA), spent).type)
    }

    @Test
    fun `an available limit names a credit card`() {
        val spent = kestrel("m1", "Spent Card no. XX7406 INR 420 at STREAMLY on 10-03-26. Avl Lmt INR 12,300")
        assertEquals(InstrumentType.CREDIT_CARD, resolve(InstrumentRegistry(regions = INDIA), spent).type)
    }

    @Test
    fun `a number first seen without a type becomes a card when a later alert calls it one`() {
        val registry = InstrumentRegistry(regions = INDIA)
        val first = resolve(registry, kestrel("m1", "INR 420 spent on XX7406 at STREAMLY on 10-03-26"))
        assertEquals("a guess until something says otherwise", InstrumentType.BANK_ACCOUNT, first.type)

        val card = resolve(registry, kestrel("m2", "INR 99 spent on Kestrel Bank Credit Card XX7406 at CAFE"))
        assertEquals(first.instrumentId, card.instrumentId)
        assertEquals(InstrumentType.CREDIT_CARD, card.type)
        val instrument = registry.instrument("i-7406")!!
        assertEquals(InstrumentType.CREDIT_CARD, instrument.type)
        assertEquals(registry.numbered("7406", InstrumentType.CREDIT_CARD, "KSTRBK").label, instrument.label)
        assertFalse(instrument.label, "A/c" in instrument.label)
    }

    @Test
    fun `the card's type doesn't depend on which alert is read first`() {
        val registry = InstrumentRegistry(regions = INDIA)
        resolve(registry, kestrel("m2", "INR 99 spent on Kestrel Bank Credit Card XX7406 at CAFE"))
        val later = resolve(registry, kestrel("m1", "INR 420 spent on XX7406 at STREAMLY on 10-03-26"))
        assertEquals(InstrumentType.CREDIT_CARD, later.type)
        assertEquals(InstrumentType.CREDIT_CARD, registry.instrument("i-7406")!!.type)
    }

    @Test
    fun `a number the text calls an account stays one`() {
        val registry = InstrumentRegistry(regions = INDIA)
        resolve(registry, kestrel("m1", "INR 420 debited from Kestrel Bank A/c XX7406"))
        resolve(registry, kestrel("m2", "INR 99 spent on Kestrel Bank Credit Card XX7406 at CAFE"))
        assertEquals(InstrumentType.BANK_ACCOUNT, registry.instrument("i-7406")!!.type)
    }

    @Test
    fun `a quick-add is cash unless its words say how it was paid`() {
        val registry = InstrumentRegistry(regions = INDIA)
        val cash = resolve(registry, quickAdd("q1", "Gave 500 to Raju for milk"))
        assertEquals("i-cash", cash.instrumentId)
        assertEquals(InstrumentType.CASH, cash.type)
        assertEquals("i-cash", resolve(registry, quickAdd("q2", "paid 120 for tea, cash")).instrumentId)

        val upi = resolve(registry, quickAdd("q3", "paid 300 to Raju by UPI"))
        assertTrue(upi.instrumentId != "i-cash")
        val card = resolve(registry, quickAdd("q4", "spent 900 on shoes with my credit card"))
        assertEquals(InstrumentType.CREDIT_CARD, card.type)
    }

    private fun quickAdd(id: String, body: String) = Msg(
        id,
        "2026-03-10 09:00:00",
        100_00,
        last4 = null,
        source = SourceType.QUICK_ADD,
        sender = "user",
        body = body,
    )

    private fun kestrel(id: String, body: String) =
        Msg(id, "2026-03-10 09:00:00", 100_00, last4 = "7406", sender = "AX-KSTRBK-S", body = body)

    private fun hdfc(id: String, last4: Int, body: String) =
        Msg(id, "2026-03-10 09:00:00", 100_00, last4 = last4.toString(), sender = "AD-HDFCBK-S", body = body)

    @Test
    fun `confirming labels the instrument and takes it off the confirm list`() {
        val registry = InstrumentRegistry(regions = INDIA)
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
        val registry = InstrumentRegistry(known = listOf(lite), regions = INDIA)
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
        val registry = InstrumentRegistry(regions = INDIA)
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

    private companion object {
        const val PAYMENT_CREDITED = "HDFC Bank Cardmember, Online Payment of Rs.2477 vide Ref# QX12 was credited " +
            "to your card ending 4417"
    }
}
