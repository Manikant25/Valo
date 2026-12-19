package com.manikant.valo.domain.ingest.pipeline

import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.rawMessage
import com.manikant.valo.domain.ingest.INDIA
import com.manikant.valo.domain.ingest.INDIA_CONFIG
import com.manikant.valo.domain.ingest.IngestPipeline
import com.manikant.valo.domain.ingest.IngestResult
import com.manikant.valo.domain.ingest.TestMessages.inr
import com.manikant.valo.domain.ledger.InstrumentRegistry
import com.manikant.valo.domain.ledger.ReconciledLedger
import com.manikant.valo.domain.ledger.Reconciler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/**
 * A month of a real user's HDFC and Axis messages, templates only: every transaction reaches
 * the ledger on the right instrument with the right kind, a card bill paid through CRED is an
 * internal move, and notices never become transactions. All values are invented look-alikes.
 */
class BankFormatsEndToEndTest {

    private class Inbox(val results: List<IngestResult>, val ledger: ReconciledLedger)

    private fun sms(sender: String, at: String, body: String) =
        rawMessage(SourceType.SMS, sender, body, Instant.parse("$at+05:30"))

    private val inbox = listOf(
        sms("AD-HDFCBK-S", "2026-03-02T09:15:00", upi("139.00", "TIFFIN TRAIL", "02/03/26", "600712345601")),
        sms(
            "VM-HDFCBK-T",
            "2026-03-03T21:12:05",
            "Spent Rs.2477 On HDFC Bank Card 4417 At QUICKBASKET INSTA On 2026-03-03:21:12:01.Not You? " +
                "To Block+Reissue Call 18005550101/SMS BLOCK CC 4417 to 9000000001",
        ),
        sms(
            "JX-AXISBK-S",
            "2026-03-04T19:22:20",
            listOf(
                "Spent INR 450.75 ",
                "using Axis Bank Credit Card no. XX7730 on 04-03-26 19:22:11 IST at ",
                "ZOMBITE.IN. ",
                "Avl limit: INR 1,18,240.25. Not you? SMS BLOCK 7730 to 910000000002",
            ).joinToString("\n"),
        ),
        sms(
            "JX-HDFCBK-S",
            "2026-03-05T08:00:00",
            "PAYMENT ALERT! \nINR 23,450.00 deducted from HDFC Bank A/C No 5521 towards " +
                "NORTHWIND HOUSING FINANCE LTD UMRN: HDFC0000000000123456",
        ),
        sms("AD-HDFCBK-S", "2026-03-10T09:00:00", upi("2,477.00", "CRED Club", "10/03/26", "600712345602")),
        sms(
            "CP-HDFCBK-S",
            "2026-03-11T18:30:00",
            "HDFC Bank Cardmember, Online Payment of Rs.2477.00 vide Ref# QX12AB34 was credited to your card " +
                "ending 4417 On 11/MAR/2026_value Date 11/MAR/2026",
        ),
        sms(
            "AD-AXISBK",
            "2026-03-12T10:00:00",
            "Congratulations! Cashback of INR 150 has been credited to your Axis Bank Kite Credit Card XX7730 " +
                "towards your spends from 01-02-26 to 28-02-26.",
        ),
        sms(
            "JK-AXISBK-S",
            "2026-03-14T12:00:00",
            "Payment of INR 8,200 has been received towards your Axis Bank Credit Card XX7730 on 14-03-26 - Axis Bank",
        ),
        sms(
            "VM-HDFCBK-T",
            "2026-03-15T10:00:00",
            "Dear Customer, transaction alerts for A/c XX5521 debited on 14-03-26 were resent in error due to " +
                "a technical issue. Please disregard them.",
        ),
        sms(
            "VM-NWFUND-S",
            "2026-03-15T11:00:00",
            "Dear Investor, your SIP of Rs.5,000.00 in Northwind Flexi Cap Fund, Folio No 1234567/89, has been " +
                "processed at NAV 45.67.",
        ),
        sms(
            "JD-ZOMBTE-S",
            "2026-03-16T13:00:00",
            "Your payment of Rs.450 for order 4821 was not completed. Any amount debited will get refunded " +
                "in 5-7 working days.",
        ),
    )

    private fun run(): Inbox = runBlocking {
        val pipeline = IngestPipeline(INDIA_CONFIG)
        val results = inbox.map { pipeline.process(it) }
        val captured = results.filterIsInstance<IngestResult.Accepted>().map { it.captured }
        Inbox(results, Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(captured))
    }

    @Test
    fun `every transaction is read and every notice is left out`() {
        val inbox = run()
        val accepted = inbox.results.count { it is IngestResult.Accepted }
        val dropped = inbox.results.filterIsInstance<IngestResult.Dropped>().map { it.classification.rule }
        assertEquals(8, accepted)
        assertEquals(listOf("BANK_CORRECTION", "INVESTMENT_NOTICE", "PENDING_REFUND"), dropped)
        assertTrue(inbox.results.none { it is IngestResult.NeedsReview })
    }

    @Test
    fun `each transaction lands on its labelled instrument with its kind`() {
        val ledger = run().ledger
        val labels = ledger.instruments.associate { it.id to it.label }
        val rows = ledger.transactions.map { "${labels[it.instrumentId]} ${it.kind} ${it.amount.minor}" }
        assertEquals(
            listOf(
                "HDFC Bank ••5521 PURCHASE 13900",
                "HDFC Card ••4417 PURCHASE 247700",
                "Axis Card ••7730 PURCHASE 45075",
                "HDFC Bank ••5521 EMI 2345000",
                "HDFC Bank ••5521 CARD_BILL_PAYMENT 247700",
                "HDFC Card ••4417 CARD_BILL_PAYMENT 247700",
                "Axis Card ••7730 INCOME 15000",
                "Axis Card ••7730 CARD_BILL_PAYMENT 820000",
            ),
            rows,
        )
        assertEquals(
            listOf("HDFC Bank ••5521", "HDFC Card ••4417", "Axis Card ••7730").sorted(),
            labels.values.sorted(),
        )
    }

    @Test
    fun `a card bill paid through CRED and the card's credit are one internal move`() {
        val ledger = run().ledger
        val bill = ledger.transactions.filter { it.amount == inr(2477) && it.kind == TxnKind.CARD_BILL_PAYMENT }
        assertEquals(2, bill.size)
        val pair = ledger.links.single { it.linkType == LinkType.TRANSFER_PAIR }
        assertEquals(bill.map { it.id }.toSet(), setOf(pair.fromId, pair.toId))
    }

    private fun upi(amount: String, payee: String, date: String, ref: String) = listOf(
        "Sent Rs.$amount",
        "From HDFC Bank A/C *5521",
        "To $payee",
        "On $date",
        "Ref $ref",
        "Not You?",
        "Call 18005550101/SMS BLOCK UPI to 9000000001",
    ).joinToString("\n")
}
