package com.manikant.valo.domain.ingest.templates

import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.INDIA
import com.manikant.valo.domain.ingest.TestMessages.DAY
import com.manikant.valo.domain.ingest.TestMessages.sms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The real HDFC Bank and Axis Bank formats. Every message here is a made-up look-alike: the
 * structure is the bank's, the amounts, names, digits, references and phone numbers are invented.
 *
 * A reading is summarised as `format | paise | direction | kind | last 4 | merchant | ref |
 * balance paise | date`, with `-` for an absent field.
 */
class BankFormatTemplatesTest {

    private val parser = TemplateParser(INDIA)

    private fun read(body: String, sender: String): Pair<String, ExtractedTransaction>? =
        (parser.parse(sms(body, sender), DAY) as? TemplateMatch.Transaction)
            ?.takeIf { it.senderVerified }
            ?.let { it.formatId to it.extraction }

    private fun summary(body: String, sender: String): String? = read(body, sender)?.let { (formatId, txn) ->
        listOf(
            formatId,
            txn.amount.minor,
            txn.direction,
            txn.kind,
            txn.accountLast4,
            txn.merchant,
            txn.refNo,
            txn.balance?.minor,
            txn.date,
        ).joinToString(" | ") { it?.toString() ?: "-" }
    }

    @Test
    fun `reads an HDFC UPI debit printed over several lines`() {
        assertEquals(
            "hdfc_upi_sent | 13900 | DEBIT | PURCHASE | 5521 | TIFFIN TRAIL | 600712345678 | - | 2026-03-18",
            summary(UPI_SENT, "AD-HDFCBK-S"),
        )
        val toApp = UPI_SENT.replace("TIFFIN TRAIL", "LEDGERLY CLUB").replace("Rs.139.00", "Rs.12,480.50")
        assertEquals(
            "hdfc_upi_sent | 1248050 | DEBIT | PURCHASE | 5521 | LEDGERLY CLUB | 600712345678 | - | 2026-03-18",
            summary(toApp, "JM-HDFCBK-T"),
        )
    }

    @Test
    fun `reads both HDFC credit card spend styles`() {
        val styleA = "Spent Rs.2477 On HDFC Bank Card 4417 At QUICKBASKET INSTA On 2026-03-19:21:12:01.Not You? " +
            "To Block+Reissue Call 18005550101/SMS BLOCK CC 4417 to 9000000001"
        assertEquals(
            "hdfc_card_spent | 247700 | DEBIT | PURCHASE | 4417 | QUICKBASKET INSTA | - | - | 2026-03-19",
            summary(styleA, "VM-HDFCBK-T"),
        )
        val styleB = "Rs.1,049.00 spent on HDFC Bank Card x4417 at TRENDORA*PUN on 2026-03-20:09:05:44.Not U? " +
            "To Block & Reissue Call 18005550101/SMS BLOCK CC 4417 to 9000000001"
        assertEquals(
            "hdfc_card_spent_b | 104900 | DEBIT | PURCHASE | 4417 | TRENDORA*PUN | - | - | 2026-03-20",
            summary(styleB, "JD-HDFCBK"),
        )
    }

    @Test
    fun `reads an Axis credit card spend with its available limit`() {
        val body = listOf(
            "Spent INR 450.75 ",
            "using Axis Bank Credit Card no. XX7730 on 19-03-26 19:22:11 IST at ",
            "ZOMBITE.IN. ",
            "Avl limit: INR 1,18,240.25. Not you? SMS BLOCK 7730 to 910000000002",
        ).joinToString("\n")
        assertEquals(
            "axis_card_spent | 45075 | DEBIT | PURCHASE | 7730 | ZOMBITE.IN | - | 11824025 | 2026-03-19",
            summary(body, "AX-AXISBK-S"),
        )
    }

    @Test
    fun `reads card bill payments received by HDFC and Axis`() {
        val credited = "HDFC Bank Cardmember, Online Payment of Rs.12480.50 vide Ref# QX12AB34 was credited to " +
            "your card ending 4417 On 18/MAR/2026_value Date 18/MAR/2026"
        assertEquals(
            "hdfc_card_payment_credited | 1248050 | CREDIT | CARD_BILL_PAYMENT | 4417 | - | QX12AB34 | - | 2026-03-18",
            summary(credited, "CP-HDFCBK-S"),
        )
        val received = "DEAR HDFCBANK CARDMEMBER, PAYMENT OF Rs. 5000.00 RECEIVED TOWARDS YOUR CREDIT CARD ENDING " +
            "WITH 4417 ON 5-3-2026.YOUR AVAILABLE LIMIT IS RS. 1,23,456.78"
        assertEquals(
            "hdfc_card_payment_received | 500000 | CREDIT | CARD_BILL_PAYMENT | 4417 | - | - | 12345678 | 2026-03-05",
            summary(received, "VK-HDFCBK"),
        )
        val axis = "Payment of INR 8,200 has been received towards your Axis Bank Credit Card XX7730 on 17-03-26 " +
            "- Axis Bank"
        assertEquals(
            "axis_card_payment_received | 820000 | CREDIT | CARD_BILL_PAYMENT | 7730 | - | - | - | 2026-03-17",
            summary(axis, "JK-AXISBK-S"),
        )
    }

    @Test
    fun `a NACH debit to a lender is an EMI, to anyone else a plain debit`() {
        assertEquals(
            "hdfc_nach_debit | 2345000 | DEBIT | EMI | 5521 | NORTHWIND HOUSING FINANCE LTD | - | - | -",
            summary(NACH, "JX-HDFCBK-S"),
        )
        val insurance = NACH.replace("NORTHWIND HOUSING FINANCE LTD", "ACORN LIFE INSURANCE")
        assertEquals(
            "hdfc_nach_debit | 2345000 | DEBIT | PURCHASE | 5521 | ACORN LIFE INSURANCE | - | - | -",
            summary(insurance, "JX-HDFCBK-S"),
        )
    }

    @Test
    fun `NACH lenders are read in the shapes banks print them, truncated ones included`() {
        val lenders = listOf(
            "ORCHID FINSERV LTD",
            "SUNPEAK FINCORP LIMITED",
            "BRIGHTWAY FINANCIAL SERVICES",
            "TERRA HOME LOANS",
            "MAPLEWOOD CAPITAL LTD",
            "RIVERSTONE FIN LTD",
            "QUILL LENDING PVT LTD",
            "NORTHWIND HOUSING FINANCE LTD",
        )
        lenders.forEach { lender ->
            val kind = read(NACH.replace("NORTHWIND HOUSING FINANCE LTD", lender), "JX-HDFCBK-S")?.second?.kind
            assertEquals(lender, TxnKind.EMI, kind)
        }
        listOf("ACORN LIFE INSURANCE", "BLUEFIN MUTUAL FUND", "CEDAR SECURITIES LTD", "FINEDGE GYM").forEach { payee ->
            val kind = read(NACH.replace("NORTHWIND HOUSING FINANCE LTD", payee), "JX-HDFCBK-S")?.second?.kind
            assertEquals(payee, TxnKind.PURCHASE, kind)
        }
    }

    @Test
    fun `a generic bank debit over NACH to a lender is an EMI`() {
        val body = "Dear Customer, your A/c XX5521 is debited for Rs 23,450.00 on 05-03-26 10:15 towards " +
            "NACH/NORTHWIND HOUSING FINANCE LTD. Ref: NACH123456789. Bal: Rs 41,200.00 -Zenith Bank"
        assertEquals(TxnKind.EMI, read(body, "AD-ZENBNK")?.second?.kind)
        val sip = body.replace("NORTHWIND HOUSING FINANCE LTD", "BLUEFIN MUTUAL FUND")
        assertEquals(TxnKind.PURCHASE, read(sip, "AD-ZENBNK")?.second?.kind)
    }

    @Test
    fun `reads Axis card cashback as a credit naming the cashback`() {
        val body = "Congratulations! Cashback of INR 150 has been credited to your Axis Bank Kite Credit Card " +
            "XX7730 towards your spends from 01-02-26 to 28-02-26."
        assertEquals(
            "axis_card_cashback | 15000 | CREDIT | INCOME | 7730 | Cashback | - | - | -",
            summary(body, "AD-AXISBK"),
        )
    }

    @Test
    fun `reads an HDFC deposit over NEFT or RTGS as income from the payer`() {
        val salary = "Update! INR 1,52,300.00 deposited in HDFC Bank A/c XX4821 on 20-MAR-26 for NEFT Cr-KSTR0001234-" +
            "NORTHWIND LABS PRIVATE LIMIT-ASHA VERMA-KSTRP00123456789.Avl bal INR 1,60,512.40. " +
            "Cheque deposits in A/C are subject to clearing"
        assertEquals(
            "hdfc_deposit_transfer | 15230000 | CREDIT | INCOME | 4821 | NORTHWIND LABS PRIVATE LIMIT | " +
                "KSTRP00123456789 | 16051240 | 2026-03-20",
            summary(salary, "VD-HDFCBK-S"),
        )
        val rtgs = salary.replace(
            "NEFT Cr-KSTR0001234-NORTHWIND LABS PRIVATE LIMIT",
            "RTGS Cr-ZNRA0000042-P.K. TRADERS",
        )
        assertEquals("P.K. TRADERS", read(rtgs, "VD-HDFCBK-S")?.second?.merchant)
    }

    @Test
    fun `reads any other HDFC deposit with its narration as the payee`() {
        val cheque = "Update! INR 8,000.00 deposited in HDFC Bank A/c XX4821 on 19-MAR-26 for CHQ DEP - MICR CLG - " +
            "RIVERTON WBO.Avl bal INR 18,240.00. Cheque deposits in A/C are subject to clearing"
        assertEquals(
            "hdfc_deposit | 800000 | CREDIT | INCOME | 4821 | CHQ DEP - MICR CLG - RIVERTON WBO | - | 1824000 | " +
                "2026-03-19",
            summary(cheque, "AD-HDFCBK-S"),
        )
    }

    @Test
    fun `an HDFC ACH auto pay to a lender is an EMI`() {
        val autoPay = "Auto Pay (ACH Mandate) Success: Rs. 23,450.00 from HDFC Bank A/c X5521 To: NORTHWIND HOUSING " +
            "FINANCE LTD UMRN: HDFC0000000000123456 Frequency: MNTH"
        assertEquals(
            "hdfc_ach_autopay | 2345000 | DEBIT | EMI | 5521 | NORTHWIND HOUSING FINANCE LTD | - | - | -",
            summary(autoPay, "AX-HDFCBK-S"),
        )
    }

    @Test
    fun `reads a Bank of Baroda UPI debit, dated by the message`() {
        val body = "Rs.240.00 Dr. from A/C XXXXXX7310 and Cr. to chai.corner@okpaykite. Ref:601234567890. " +
            "AvlBal:Rs5,812.55(2026:03:20 09:14:05). Not you? Call 18005550199/5044-BOB"
        assertEquals(
            "bob_upi_dr_cr | 24000 | DEBIT | PURCHASE | 7310 | chai.corner@okpaykite | 601234567890 | 581255 | -",
            summary(body, "JD-BOBSMS-S"),
        )
        assertNull(read(body, "JD-HDFCBK-S"))
    }

    @Test
    fun `reads Bank of Baroda BOBTXN debits and credits`() {
        val end = ". Total Bal:Rs.12,480.50CR. Avlbl Amt:Rs.12,480.50(20-03-2026 10:22:33) - Bank of Baroda"
        assertEquals(
            "bob_txn_debit | 35000 | DEBIT | PURCHASE | 7310 | - | 601234567890 | 1248050 | 2026-03-20",
            summary("Rs.350 transferred from A/c ...7310 to:UPI/601234567890$end", "VM-BOBTXN-S"),
        )
        assertEquals(
            "bob_txn_debit | 500000 | DEBIT | PURCHASE | 7310 | NORTHWIND MF | - | 1248050 | 2026-03-20",
            summary("Rs.5000 transferred from A/c ...7310 to:ACHDR/NORTHWIND MF$end", "VM-BOBTXN-S"),
        )
        assertEquals(
            "bob_txn_credit_upi | 120000 | CREDIT | INCOME | 7310 | asha.verma_kstr | 601234567891 | 1248050 | " +
                "2026-03-20",
            summary("Rs.1200 Credited to A/c ...7310 thru UPI/601234567891 by asha.verma_kstr$end", "VM-BOBTXN-S"),
        )
        assertEquals(
            "bob_txn_credit_from | 250000 | CREDIT | INCOME | 7310 | - | 12345678901234 | 1248050 | 2026-03-20",
            summary("Rs.2500 Credited to A/c ...7310 from:12345678901234  $end", "VM-BOBTXN-S"),
        )
        assertNull(read("Rs.350 transferred from A/c ...7310 to:UPI/601234567890$end", "VM-BOBSMS-S"))
    }

    @Test
    fun `reads a Bank of Baroda UPI debit that names the payee, with the reference BOBTXN prints`() {
        val body =
            "Rs 349.00 debited from A/C XXXXXX7310 and credited to paytm-88120045@ptkstr UPI Ref:601234567890. " +
                "Not you? Call 18005550199 -BOB"
        assertEquals(
            "bob_upi_debited_credited | 34900 | DEBIT | PURCHASE | 7310 | paytm-88120045@ptkstr | 601234567890 | - | -",
            summary(body, "JD-BOBSMS-S"),
        )
    }

    @Test
    fun `reads an HDFC card reversal as a reversal naming the merchant`() {
        val body =
            "Transaction Reversed!On HDFC Bank CREDIT Card xx4417 Amt: Rs.1299 By QUICKBASKET                101 " +
                "On 2026-03-19:21:12:01"
        assertEquals(
            "hdfc_card_reversed | 129900 | CREDIT | REVERSAL | 4417 | QUICKBASKET | - | - | 2026-03-19",
            summary(body, "VM-HDFCBK-T"),
        )
    }

    @Test
    fun `reads an HDFC UPI credit alert from a VPA`() {
        val body = listOf(
            "Credit Alert!",
            "Rs.750.00 credited to HDFC Bank A/c XX4821 on 19-03-26 from VPA *5521@okkstr (UPI 601234567892)",
        ).joinToString("\n")
        assertEquals(
            "hdfc_credit_alert_vpa | 75000 | CREDIT | INCOME | 4821 | *5521@okkstr | 601234567892 | - | 2026-03-19",
            summary(body, "AD-HDFCBK-S"),
        )
    }

    @Test
    fun `reads Axis card spends printed one field a line`() {
        val lines = listOf(
            "Spent",
            "Card no. XX7730",
            "INR 899",
            "19-03-26 19:22:11",
            "ZOMBITE.IN",
            "Avl Lmt INR 1,18,240.25",
            "SMS BLOCK 7730 to 910000000002, if not you - Axis Bank",
        ).joinToString("\n")
        assertEquals(
            "axis_card_spent_lines | 89900 | DEBIT | PURCHASE | 7730 | ZOMBITE.IN | - | 11824025 | 2026-03-19",
            summary(lines, "AX-AXISBK-S"),
        )
        val limitFirst = listOf(
            "Spent INR 899",
            "Axis Bank Card no. XX7730",
            "19-03-26 19:22:11 IST",
            "ZOMBITE.IN",
            "Avl Limit: INR 1,18,240.25",
            "Not you? SMS BLOCK 7730 to 910000000002",
        ).joinToString("\n")
        assertEquals(
            "axis_card_spent_c | 89900 | DEBIT | PURCHASE | 7730 | ZOMBITE.IN | - | 11824025 | 2026-03-19",
            summary(limitFirst, "AX-AXISBK-S"),
        )
    }

    @Test
    fun `a bank's format counts only from that bank's sender code`() {
        assertEquals("hdfc_upi_sent", read(UPI_SENT, "AD-HDFCBK-S")?.first)
        listOf(
            "AD-ZENBNK-S",
            "AD-AXISBK-S",
            "+919000000001",
            "HDFCBK",
            "AD-HDFCBK-P",
            "AD-HdfcBk-P",
            "HDFCAL",
        ).forEach { sender ->
            assertNull(sender, read(UPI_SENT, sender))
            val match = parser.parse(sms(UPI_SENT, sender), DAY) as TemplateMatch.Transaction
            assertEquals(sender, "hdfc_upi_sent" to false, match.formatId to match.senderVerified)
        }
    }

    @Test
    fun `a bank's header counts in mixed case and from the bank's other codes`() {
        // Invented headers in the shapes real phones show: a code registered in mixed case, and
        // a second code of the same bank with its brand letters and another tail.
        listOf("JD-HdfcBk", "VM-HdfcBk-T", "BP-HDFCAL-S", "AX-HdfcAl").forEach { sender ->
            assertEquals(sender, "hdfc_upi_sent", read(UPI_SENT, sender)?.first)
        }
        val axis = "Payment of INR 8,200 has been received towards your Axis Bank Credit Card XX7730 on 17-03-26 " +
            "- Axis Bank"
        listOf("VK-AxisCd", "AD-AXISCD-T").forEach { sender ->
            assertEquals(sender, "axis_card_payment_received", read(axis, sender)?.first)
        }
    }

    @Test
    fun `a drifted real format is no match`() {
        listOf(
            UPI_SENT.replace("Not You?", "Not you"),
            UPI_SENT.replace("18/03/26", "31/02/26"),
            UPI_SENT.replace("A/C *5521", "A/C"),
            UPI_SENT.replace("Rs.139.00", "Rs.1,39.00"),
            "Spent Rs.2477 On HDFC Bank Card 4417 At QUICKBASKET On 2026-03-19.Not You? Call 18005550101",
        ).forEach { assertNull(it, read(it, "AD-HDFCBK-S")) }
    }

    private companion object {
        val UPI_SENT = listOf(
            "Sent Rs.139.00",
            "From HDFC Bank A/C *5521",
            "To TIFFIN TRAIL",
            "On 18/03/26",
            "Ref 600712345678",
            "Not You?",
            "Call 18005550101/SMS BLOCK UPI to 9000000001",
        ).joinToString("\n")
        const val NACH = "PAYMENT ALERT! \nINR 23,450.00 deducted from HDFC Bank A/C No 5521 towards " +
            "NORTHWIND HOUSING FINANCE LTD UMRN: HDFC0000000000123456"
    }
}
