package com.manikant.valo.domain.ingest.learned

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.INDIA
import com.manikant.valo.domain.ingest.INDIA_CURRENCIES
import com.manikant.valo.domain.ingest.TestMessages.DAY
import com.manikant.valo.domain.ingest.TestMessages.extraction
import com.manikant.valo.domain.ingest.TestMessages.inr
import com.manikant.valo.domain.ingest.TestMessages.sms
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LearnedTemplatesTest {

    private val sender = "AX-TIDEBK-T"

    private fun imps(amount: String, to: String, ref: String, balance: String, date: String = "20-03-26") = sms(
        "IMPS: Rs.$amount sent from A/c XX9363 to $to A/c XX8367 on $date 10:04. IMPS Ref $ref. Bal Rs.$balance",
        sender,
    )

    private val first = imps("35000.00", "ARJUN MEHTA", "600210721189", "61500.00")
    private val verified = extraction(
        first,
        amount = inr(35000),
        kind = TxnKind.INTERNAL_TRANSFER,
        accountLast4 = "9363",
        merchant = "ARJUN MEHTA",
        refNo = "600210721189",
        balance = inr(61500),
        date = DAY,
        parsedBy = ParsedBy.USER,
        confidence = 1f,
    )

    @Test
    fun `one verified extraction reads the next message in the format`() {
        val templates = LearnedTemplates(currencies = INDIA_CURRENCIES, regions = INDIA)
        val learned = templates.learn(first, verified, DAY)!!
        assertEquals("TIDEBK", learned.senderHeader)
        assertEquals(1, learned.verifiedCount)

        val next = imps("1,250.50", "PRIYA NAIR", "601122334455", "60,249.50", date = "21-03-26")
        val read = templates.parse(next, LocalDate(2026, 3, 21))!!.extraction
        assertEquals(inr(1250, 50), read.amount)
        assertEquals("PRIYA NAIR", read.merchant)
        assertEquals("601122334455", read.refNo)
        assertEquals(inr(60249, 50), read.balance)
        assertEquals(LocalDate(2026, 3, 21), read.date)
        assertEquals("9363", read.accountLast4)
        assertEquals(ParsedBy.LEARNED_TEMPLATE, read.parsedBy)
        // No word says "transfer": the template says purchase and the ledger decides.
        assertEquals(Direction.DEBIT to TxnKind.PURCHASE, read.direction to read.kind)
    }

    @Test
    fun `templates are per sender and match whole messages only`() {
        val templates = LearnedTemplates(currencies = INDIA_CURRENCIES, regions = INDIA)
        templates.learn(first, verified, DAY)
        assertNull(templates.parse(sms(first.body, "AX-ZENBNK-T"), DAY))
        assertNull(templates.parse(sms(first.body + " Not you? Call us.", sender), DAY))
        assertNotNull(templates.parse(sms(first.body, "VM-TIDEBK"), DAY))
    }

    @Test
    fun `learning the same format again counts a verification`() {
        val templates = LearnedTemplates(currencies = INDIA_CURRENCIES, regions = INDIA)
        val id = templates.learn(first, verified, DAY)!!.id
        val again = imps("500.00", "RAVI KUMAR", "609988776655", "61000.00")
        val againVerified = verified.copy(
            rawMessageId = again.id,
            amount = inr(500),
            merchant = "RAVI KUMAR",
            refNo = "609988776655",
            balance = inr(61000),
        )
        assertEquals(id to 2, templates.learn(again, againVerified, DAY)!!.let { it.id to it.verifiedCount })
        assertEquals(3, templates.verified(id)!!.verifiedCount)
        templates.forget(id)
        assertEquals(emptyList<Any>(), templates.all)
    }

    @Test
    fun `nothing is learned from a value the text doesn't print`() {
        assertNull(LearnedTemplates.derive(first, verified.copy(amount = inr(35001)), DAY, INDIA))
        assertNull(LearnedTemplates.derive(first, verified.copy(refNo = "999"), DAY, INDIA))
    }

    @Test
    fun `a kind the fixed words state is kept, one they don't is not`() {
        val failed = sms("Txn of Rs.209.00 to TIFFINTRAIL failed but A/c XX8744 was debited. Ref 602314878984", sender)
        val failedVerified =
            extraction(
                failed,
                amount = inr(209),
                kind = TxnKind.FAILED,
                accountLast4 = "8744",
                merchant = "TIFFINTRAIL",
                refNo = "602314878984",
            )
        assertEquals(
            "FAILED",
            LearnedTemplates.derive(failed, failedVerified, DAY, INDIA)!!.fieldMap[LearnedTemplates.KIND_KEY],
        )
        val refundAsIncome =
            sms("A/c XX8744 credited with INR 418.55 on 21-Mar-26 by UPI from TRENDORA. Ref 608018214405", sender)
        val refund =
            extraction(refundAsIncome, amount = inr(418, 55), direction = Direction.CREDIT, kind = TxnKind.REFUND)
        assertEquals(
            "INCOME",
            LearnedTemplates.derive(refundAsIncome, refund, DAY, INDIA)!!.fieldMap[LearnedTemplates.KIND_KEY],
        )
    }
}
