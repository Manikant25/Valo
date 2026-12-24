package com.manikant.valo.domain.ingest.templates

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.rawMessage
import com.manikant.valo.domain.ingest.INDIA
import com.manikant.valo.domain.ingest.MessageNotice
import com.manikant.valo.domain.ingest.TestMessages
import com.manikant.valo.domain.ingest.TestMessages.DAY
import com.manikant.valo.domain.ingest.TestMessages.inr
import com.manikant.valo.domain.ingest.TestMessages.notification
import com.manikant.valo.domain.ingest.TestMessages.sms
import com.manikant.valo.domain.ingest.TestMessages.upiDebit
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateParserTest {

    private val parser = TemplateParser(INDIA)

    @Test
    fun `reads every field of a UPI debit alert`() {
        val message = sms(upiDebit("1,292.50", "46,536.97"))
        val extraction = (parser.parse(message, DAY) as TemplateMatch.Transaction).extraction
        assertEquals(inr(1292, 50), extraction.amount)
        assertEquals(Direction.DEBIT, extraction.direction)
        assertEquals("8744", extraction.accountLast4)
        assertEquals("tiffintrail.pay@zenora", extraction.merchant)
        assertEquals("607913128383", extraction.refNo)
        assertEquals(inr(46536, 97), extraction.balance)
        assertEquals(LocalDate(2026, 3, 20), extraction.date)
        assertEquals(ParsedBy.TEMPLATE, extraction.parsedBy)
        assertEquals(message.id, extraction.rawMessageId)
    }

    @Test
    fun `the rail label and the refund wording give the kind`() {
        val interest = sms(
            "ZENORA: A/c XX8744 credited with INR 1,204.00 on 31-Mar-26 by INT.PD. Ref 600210721189. " +
                "Avl Bal INR 47,740.97",
        )
        val read = (parser.parse(interest, DAY) as TemplateMatch.Transaction).extraction
        assertEquals(TxnKind.INTEREST to null, read.kind to read.merchant)
        val refund = sms(
            "Rs.2,016.90 credited to your Kestrel Bank Credit Card xx2376 on 04-NOV-26 as refund from QUICKBASKET. " +
                "Avl Lmt Rs.1,39,342.15",
        )
        assertEquals(TxnKind.REFUND, (parser.parse(refund, DAY) as TemplateMatch.Transaction).extraction.kind)
        val payment = sms(
            "Rs.13,437.49 credited to your Kestrel Bank Credit Card xx2376 on 26-OCT-26. Avl Lmt Rs.1,42,632.00",
        )
        assertEquals(TxnKind.INCOME, (parser.parse(payment, DAY) as TemplateMatch.Transaction).extraction.kind)
    }

    @Test
    fun `a perfect bank alert from a phone number is read but not trusted`() {
        val match = parser.parse(sms(upiDebit("292.00", "46536.97"), sender = "+915546407684"), DAY)
        val read = match as TemplateMatch.Transaction
        assertEquals("bank_upi_debit_a" to false, read.formatId to read.senderVerified)
        assertEquals(inr(292), read.extraction.amount)
    }

    @Test
    fun `alerts from registered service or transactional headers are verified`() {
        listOf("VM-ZENBNK-T", "AD-ZENBNK-S", "JD-ZENBNK").forEach { sender ->
            val read = parser.parse(sms(upiDebit("292.00", "46536.97"), sender = sender), DAY)
            assertTrue(sender, (read as TemplateMatch.Transaction).senderVerified)
        }
    }

    @Test
    fun `a spoofed sender is unverified, whatever the template`() {
        // A promotional header, a bare alphanumeric ID, a phone number, an email-style sender.
        listOf("VM-ZENBNK-P", "ZENBNK", "+447700900123", "alerts@zenora.example").forEach { sender ->
            val read = parser.parse(sms(upiDebit("292.00", "46536.97"), sender = sender), DAY)
            assertFalse(sender, (read as TemplateMatch.Transaction).senderVerified)
        }
    }

    @Test
    fun `shared text and notifications are not sender checked`() {
        val shared = rawMessage(SourceType.SHARE, "", upiDebit("292.00", "46536.97"), TestMessages.at())
        assertTrue((parser.parse(shared, DAY) as TemplateMatch.Transaction).senderVerified)
        val body = "Payment successful\n₹194 paid to Udupi Tiffin House\nFrom Zenora Bank A/c · UPI Ref 600210513469"
        assertTrue((parser.parse(notification(body), DAY) as TemplateMatch.Transaction).senderVerified)
    }

    @Test
    fun `a notice from an unexpected sender is not read`() {
        val statement = "Kestrel Bank Credit Card XX2376 statement generated. Total Amt Due: Rs.28,373.51. " +
            "Min Amt Due: Rs.1,418.67. Payment Due Date: 09-APR-26. Pay on time to avoid charges."
        assertTrue(parser.parse(sms(statement, sender = "CP-KSTRBK-S"), DAY) is TemplateMatch.Notice)
        listOf("CP-KSTRBK-P", "+915546407684").forEach {
            assertNull(it, parser.parse(sms(statement, sender = it), DAY))
        }
    }

    @Test
    fun `with no pack nothing matches, from any sender`() {
        val none = TemplateParser(ActiveRegions.NONE)
        listOf(TestMessages.BANK, "+915546407684").forEach {
            assertNull(it, none.parse(sms(upiDebit("292.00", "46536.97"), sender = it), DAY))
        }
    }

    @Test
    fun `a field that doesn't read means no match, not a guess`() {
        assertNull(parser.parse(sms(upiDebit("2,92.00", "46536.97")), DAY))
        assertNull(parser.parse(sms(upiDebit("292.00", "46536.97").replace("20-03-26", "31-02-26")), DAY))
        assertNull(parser.parse(sms(upiDebit("292.00", "46536.97") + " Extra text."), DAY))
    }

    @Test
    fun `notification formats match notifications only`() {
        val body = "Payment successful\n₹194 paid to Udupi Tiffin House\nFrom Zenora Bank A/c · UPI Ref 600210513469"
        val read = (parser.parse(notification(body), DAY) as TemplateMatch.Transaction).extraction
        assertEquals(inr(194) to "Udupi Tiffin House", read.amount to read.merchant)
        assertNull(read.date)
        assertNull(parser.parse(sms(body), DAY))
    }

    @Test
    fun `a card statement becomes a notice for the card cycle`() {
        val message = sms(
            "Kestrel Bank Credit Card XX2376 statement generated. Total Amt Due: Rs.28,373.51. " +
                "Min Amt Due: Rs.1,418.67. " +
                "Payment Due Date: 09-APR-26. Pay on time to avoid charges.",
            sender = "CP-KSTRBK-S",
        )
        val notice = (parser.parse(message, DAY) as TemplateMatch.Notice).notice
        val expected = MessageNotice.CardStatement("2376", DAY, inr(28373, 51), inr(1418, 67), LocalDate(2026, 4, 9))
        assertEquals(expected, notice)
    }

    @Test
    fun `reads an IMPS debit, keeping the sender's account and not the beneficiary's`() {
        val message = sms(
            "IMPS: Rs.35000.00 sent from A/c XX8744 to ARJUN MEHTA A/c XX8367 on 20-03-26 10:04. " +
                "IMPS Ref 607910721189. Bal Rs.61500.00",
        )
        val match = parser.parse(message, DAY) as TemplateMatch.Transaction
        val read = match.extraction
        assertEquals("bank_imps_debit", match.formatId)
        assertEquals(inr(35000), read.amount)
        assertEquals(Direction.DEBIT, read.direction)
        assertEquals("8744", read.accountLast4)
        assertEquals("ARJUN MEHTA", read.merchant)
        assertEquals("607910721189", read.refNo)
        assertEquals(inr(61500), read.balance)
        assertEquals(DAY, read.date)
        // Whether it is a transfer to the user's own account is the ledger's call, from the other leg.
        assertEquals(TxnKind.PURCHASE, read.kind)
    }

    @Test
    fun `reads a NEFT credit with its alphanumeric UTR`() {
        val message = sms(
            "INR 1,18,500.00 credited to your A/c XX8744 on 20 Mar 2026 via NEFT from ACME INFOTECH PVT LTD. " +
                "UTR ZENBN260790259140. Avl Bal: INR 1,48,931.78",
        )
        val match = parser.parse(message, DAY) as TemplateMatch.Transaction
        val read = match.extraction
        assertEquals("bank_salary_neft_credit", match.formatId)
        assertEquals(inr(118500), read.amount)
        assertEquals(Direction.CREDIT, read.direction)
        assertEquals("8744", read.accountLast4)
        assertEquals("ACME INFOTECH PVT LTD", read.merchant)
        assertEquals("ZENBN260790259140", read.refNo)
        assertEquals(inr(148931, 78), read.balance)
        assertEquals(DAY, read.date)
        assertEquals(TxnKind.INCOME, read.kind)
    }

    @Test
    fun `an IMPS debit or NEFT credit that drifts from its format is not read`() {
        val imps = "IMPS: Rs.35000.00 sent from A/c XX8744 to ARJUN MEHTA A/c XX8367 on 20-03-26 10:04. " +
            "IMPS Ref 607910721189. Bal Rs.61500.00"
        val neft = "INR 25,000.00 credited to your A/c XX2158 on 20 Mar 2026 via NEFT from DEEPAK JOSHI. " +
            "UTR KSTRN260790259140. Avl Bal: INR 61,800.00"
        assertNull(parser.parse(sms(imps.replace(" A/c XX8367", "")), DAY))
        assertNull(parser.parse(sms(imps.replace("20-03-26", "31-02-26")), DAY))
        assertFalse(
            (parser.parse(sms(imps, sender = "+915546407684"), DAY) as TemplateMatch.Transaction).senderVerified,
        )
        assertNull(parser.parse(sms(neft.replace("via NEFT", "via RTGS")), DAY))
        assertNull(parser.parse(sms(neft.replace("25,000.00", "25,00.00")), DAY))
        assertNull(parser.parse(notification(neft), DAY))
    }
}
