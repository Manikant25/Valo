package com.manikant.valo.domain.ingest.pipeline

import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.rawMessage
import com.manikant.valo.domain.ingest.INDIA
import com.manikant.valo.domain.ingest.INDIA_CONFIG
import com.manikant.valo.domain.ingest.IngestPipeline
import com.manikant.valo.domain.ingest.IngestResult
import com.manikant.valo.domain.ledger.InstrumentChoices
import com.manikant.valo.domain.ledger.InstrumentRegistry
import com.manikant.valo.domain.ledger.ReconciledLedger
import com.manikant.valo.domain.ledger.Reconciler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

/**
 * A bank other than HDFC and Axis, through the India pack's generic formats: its card spend and
 * its card bill payment (the account debit to the card's biller and the card's credit) get the
 * right kinds and the bank's name in the labels, from its DLT sender code alone. A sender the pack
 * doesn't know keeps its code. All values are invented look-alikes.
 */
class IndianBanksEndToEndTest {

    private fun sms(sender: String, at: String, body: String) =
        rawMessage(SourceType.SMS, sender, body, Instant.parse("$at+05:30"))

    private val inbox = listOf(
        sms(
            "VM-KOTAKB-S",
            "2026-03-05T19:22:30",
            "INR 1,250.00 spent on Kotak Credit Card XX4417 at QUICKBASKET on 05-03-26:19:22:11. " +
                "Avl Lmt: INR 98,750.00. Not you? Call 18005550101",
        ),
        sms(
            "AD-KOTAKB",
            "2026-03-20T10:00:00",
            "Rs.1250.00 debited from Kotak Bank A/c XX5521 on 20-03-26 to VPA kotakcard.bill@kotak. " +
                "UPI Ref No 600712345603. Avl Bal Rs.40000.00. Not you? Call 18005550101",
        ),
        sms(
            "JD-KOTAKB-T",
            "2026-03-20T10:05:00",
            "Rs.1250.00 credited to your Kotak Credit Card XX4417 on 20-03-26. Avl Lmt Rs.1,00,000.00",
        ),
        sms(
            "VM-PNBSMS-S",
            "2026-03-21T09:00:00",
            "Rs.300.00 debited from PNB A/c XX9012 on 21-03-26 to VPA chaiwala@pnb. " +
                "UPI Ref No 600712345604. Avl Bal Rs.9700.00. Not you? Call 18005550101",
        ),
        sms(
            "VM-ZENBNK-S",
            "2026-03-22T12:00:00",
            "INR 640.00 spent on Zenora Credit Card XX3301 at BOOKNOOK on 22-03-26:11:59:40. " +
                "Avl Lmt: INR 49,360.00. Not you? Call 18005550101",
        ),
    )

    private fun ledger(choices: InstrumentChoices = InstrumentChoices()): ReconciledLedger = runBlocking {
        val pipeline = IngestPipeline(INDIA_CONFIG)
        val results = inbox.map { pipeline.process(it) }
        assertEquals(results.toString(), inbox.size, results.count { it is IngestResult.Accepted })
        val captured = results.filterIsInstance<IngestResult.Accepted>().map { it.captured }
        Reconciler(InstrumentRegistry(regions = INDIA, choices = choices)).reconcile(captured)
    }

    @Test
    fun `a card spend and a card bill payment get their kinds and the bank's labels`() {
        val ledger = ledger()
        val labels = ledger.instruments.associate { it.id to it.label }
        val rows = ledger.transactions.map { "${labels[it.instrumentId]} ${it.kind} ${it.amount.minor}" }
        assertEquals(
            listOf(
                "Kotak Card ••4417 PURCHASE 125000",
                "Kotak Bank ••5521 CARD_BILL_PAYMENT 125000",
                "Kotak Card ••4417 CARD_BILL_PAYMENT 125000",
                "PNB Bank ••9012 PURCHASE 30000",
                "ZENBNK Credit Card ••3301 PURCHASE 64000",
            ),
            rows,
        )
        val bill = ledger.transactions.filter { it.kind == TxnKind.CARD_BILL_PAYMENT }.map { it.id }.toSet()
        val pair = ledger.links.single { it.linkType == LinkType.TRANSFER_PAIR }
        assertEquals(bill, setOf(pair.fromId, pair.toId))
        assertEquals(
            mapOf(
                "Kotak Card ••4417" to "Kotak Bank",
                "Kotak Bank ••5521" to "Kotak Bank",
                "PNB Bank ••9012" to "PNB Bank",
            ),
            ledger.instruments.filter { it.issuer?.endsWith("Bank") == true }.associate { it.label to it.issuer },
        )
    }

    @Test
    fun `a label the user confirmed beats the pack's bank name`() {
        val discovered = ledger().instruments.single { it.id == "i-4417" }
        val mine = discovered.copy(label = "Travel card", confirmedByUser = true)
        val after = ledger(InstrumentChoices(listOf(InstrumentChoice(mine))))
        val labels = after.instruments.associate { it.id to it.label }
        assertEquals("Travel card", labels["i-4417"])
        assertEquals("Kotak Bank ••5521", labels["i-5521"])
        assertEquals(
            listOf(TxnKind.PURCHASE, TxnKind.CARD_BILL_PAYMENT),
            after.transactions.filter { it.instrumentId == "i-4417" }.map { it.kind },
        )
    }

    @Test
    fun `the main Indian banks are named by their sender codes`() {
        val names = listOf("SBIINB", "ICICIB", "HDFCBK", "AXISBK", "KOTAKB", "BOBTXN", "IDFCFB", "INDUSB", "AUBANK")
            .map { INDIA.bankName(it) }
        assertEquals(listOf("SBI", "ICICI", "HDFC", "Axis", "Kotak", "BoB", "IDFC First", "IndusInd", "AU"), names)
        val registry = InstrumentRegistry(regions = INDIA)
        assertEquals(
            "Bank of India ••7001",
            registry.numbered("7001", InstrumentType.BANK_ACCOUNT, "BOIIND").label,
        )
    }
}
