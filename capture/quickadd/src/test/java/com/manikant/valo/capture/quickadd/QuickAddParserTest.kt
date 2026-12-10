package com.manikant.valo.capture.quickadd

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessageId
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

class QuickAddParserTest {

    private val parser = QuickAddParser()
    private val ist = TimeZone.of("Asia/Kolkata")

    /** 9 Dec 2026, 00:30 IST: still 8 Dec in UTC, so the time zone matters. */
    private val now = Instant.parse("2026-12-08T19:00:00Z")
    private val today = LocalDate(2026, 12, 9)

    private fun parse(text: String) = checkNotNull(parser.parse(text, now, ist)) { "no entry for: $text" }

    private fun inr(rupees: Long) = Money.ofMajor(rupees, Currency.INR)

    @Test
    fun `reads the cash example from the spec`() {
        val entry = parse("Gave 500 to Raju for milk, cash")

        assertEquals(inr(500), entry.draft.amount)
        assertEquals(Direction.DEBIT, entry.draft.direction)
        assertEquals(TxnKind.PURCHASE, entry.draft.kind)
        assertEquals("Raju", entry.counterparty)
        assertEquals("Raju", entry.draft.merchant)
        assertEquals("milk", entry.purpose)
        assertEquals(InstrumentType.CASH, entry.paidWith)
        assertEquals(today, entry.draft.date)
        assertEquals(ParsedBy.USER, entry.draft.parsedBy)
        assertEquals(0.9f, entry.draft.confidence)
    }

    @Test
    fun `builds a quick-add raw message with a stable id`() {
        val entry = parse("  paid 1,200 rent ")

        assertEquals(SourceType.QUICK_ADD, entry.message.sourceType)
        assertEquals(QuickAddParser.SENDER, entry.message.sender)
        assertEquals("paid 1,200 rent", entry.message.body)
        assertEquals(now, entry.message.receivedAt)
        assertEquals(RawMessageId.of(SourceType.QUICK_ADD, "user", now, "paid 1,200 rent"), entry.message.id)
        assertEquals(entry.message.id, entry.draft.rawMessageId)
        assertEquals(entry, parse("paid 1,200 rent"))
    }

    @Test
    fun `leftover words become the purpose`() {
        val entry = parse("paid 1,200 rent")
        assertEquals(inr(1_200), entry.draft.amount)
        assertEquals("rent", entry.purpose)
        assertNull(entry.counterparty)
        assertNull(entry.paidWith)
    }

    @Test
    fun `credit verbs and payers`() {
        val entry = parse("got 2k from Amit via UPI")
        assertEquals(inr(2_000), entry.draft.amount)
        assertEquals(Direction.CREDIT, entry.draft.direction)
        assertEquals(TxnKind.INCOME, entry.draft.kind)
        assertEquals("Amit", entry.counterparty)
        assertEquals(InstrumentType.UPI_HANDLE, entry.paidWith)
    }

    @Test
    fun `a payee after at, a purpose after on, and yesterday`() {
        val entry = parse("spent ₹250 on chai at Chai Corner yesterday")
        assertEquals(inr(250), entry.draft.amount)
        assertEquals("Chai Corner", entry.counterparty)
        assertEquals("chai", entry.purpose)
        assertEquals(LocalDate(2026, 12, 8), entry.draft.date)
    }

    @Test
    fun `romanised Hindi`() {
        val gave = parse("maine Raju ko 300 diye")
        assertEquals("Raju", gave.counterparty)
        assertEquals(Direction.DEBIT, gave.draft.direction)

        val took = parse("Amit se 5000 liye")
        assertEquals("Amit", took.counterparty)
        assertEquals(Direction.CREDIT, took.draft.direction)

        val forMilk = parse("doodh ke liye 60 diye cash")
        assertEquals("doodh", forMilk.purpose)
        assertEquals(Direction.DEBIT, forMilk.draft.direction)
        assertEquals(inr(60), forMilk.draft.amount)
        assertEquals(InstrumentType.CASH, forMilk.paidWith)
    }

    @Test
    fun `amount shorthand and currency markers`() {
        assertEquals(inr(1_500), parse("paid 1.5k for groceries").draft.amount)
        assertEquals(inr(2_50_000), parse("received 2.5 lakh bonus").draft.amount)
        assertEquals(Money(80_50, Currency.INR), parse("auto Rs. 80.50").draft.amount)
        assertEquals(inr(450), parse("lunch 450 rupees").draft.amount)
        assertEquals(inr(1_23_456), parse("paid ₹1,23,456 to Tidewell Motors").draft.amount)
    }

    @Test
    fun `a currency-marked number wins over a bare one`() {
        val entry = parse("bought 2 kg rice for ₹180")
        assertEquals(inr(180), entry.draft.amount)
        assertEquals(0.9f, entry.draft.confidence)
    }

    @Test
    fun `two bare numbers take the first and lower the confidence`() {
        val entry = parse("paid 180 for 2 kg rice")
        assertEquals(inr(180), entry.draft.amount)
        assertEquals(0.7f, entry.draft.confidence, 0.0001f)
    }

    @Test
    fun `without a verb it guesses a debit with less confidence`() {
        val entry = parse("Rent 15000")
        assertEquals(Direction.DEBIT, entry.draft.direction)
        assertEquals("Rent", entry.purpose)
        assertEquals(0.6f, entry.draft.confidence)
    }

    @Test
    fun `income, refund and ATM words decide the kind`() {
        assertEquals(
            TxnKind.INCOME to Direction.CREDIT,
            parse("salary 50000").let {
                it.draft.kind to it.draft.direction
            },
        )
        assertEquals(
            TxnKind.REFUND to Direction.CREDIT,
            parse("refund 320 from Amberline Mart").let { it.draft.kind to it.draft.direction },
        )
        assertEquals(TxnKind.ATM_WITHDRAWAL, parse("withdrew 2000 from ATM").draft.kind)
    }

    @Test
    fun `payment modes`() {
        assertEquals(InstrumentType.CREDIT_CARD, parse("paid 999 by credit card").paidWith)
        assertEquals(InstrumentType.DEBIT_CARD, parse("paid 999 by debit card").paidWith)
        assertEquals(InstrumentType.UPI_LITE, parse("paid 40 with upi lite").paidWith)
        assertEquals(InstrumentType.WALLET, parse("paid 40 from wallet").paidWith)
    }

    @Test
    fun `mixed verbs lower the confidence`() {
        assertTrue(parse("got 500 from Amit and gave it to Raju").draft.confidence < 0.9f)
    }

    @Test
    fun `no amount means no entry`() {
        listOf("", "   ", "gave Raju money", "paid 0 rent", "₹").forEach {
            assertNull(it, parser.parse(it, now, ist))
        }
    }
}
