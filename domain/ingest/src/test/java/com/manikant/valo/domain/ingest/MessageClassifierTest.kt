package com.manikant.valo.domain.ingest

import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.domain.ingest.TestMessages.sms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageClassifierTest {

    private val classifier = MessageClassifier(INDIA)

    private fun classOf(body: String, sender: String = TestMessages.BANK) =
        classifier.classify(sms(body, sender)).messageClass

    @Test
    fun `a deposit that prints the balance is money in, not a balance update`() {
        assertEquals(
            MessageClass.TRANSACTION,
            classOf(
                "Update! INR 52,300.00 deposited in HDFC Bank A/c XX4821 on 20-MAR-26 for NEFT Cr-KSTR0001234-" +
                    "NORTHWIND LABS-ASHA VERMA-KSTRP001.Avl bal INR 60,512.40.",
            ),
        )
        assertEquals(MessageClass.BALANCE_INFO, classOf("Avl bal in your A/c XX4821 is INR 60,512.40 as on 20-MAR-26."))
    }

    @Test
    fun `bank short forms for a debit are money verbs`() {
        assertEquals(
            MessageClass.TRANSACTION,
            classOf("Rs.240.00 Dr. from A/C XXXXXX7310 and Cr. to chai.corner@okpaykite. Ref:6012. AvlBal:Rs5,812.55"),
        )
        assertEquals(
            MessageClass.TRANSACTION,
            classOf("Auto Pay (ACH Mandate) Success: Rs. 23,450.00 from HDFC Bank A/c X5521 To: NORTHWIND HOUSING FIN"),
        )
    }

    @Test
    fun `a shop's note that a refund was initiated moves no money yet`() {
        listOf(
            "Hi Asha! Refund of Rs. 1299 has been initiated & will reflect in 5-7 business days in your source " +
                "account.",
            "Refund of Rs 349 has been initiated for Tiffin order 123456. Updated balance should reflect shortly.",
            "Dear customer, your refund reference number for Rs 85.5 is 4411223344-1-R1. https://example.com/refunds",
        ).forEach { assertEquals(it, MessageClass.OTHER, classOf(it, "AD-TIFFIN-S")) }
        assertEquals(
            MessageClass.TRANSACTION,
            classOf("Rs.1,299.00 credited to your A/c XX4821 as refund from QUICKBASKET. Avl Bal Rs.5,000.00"),
        )
    }

    @Test
    fun `an OTP naming an amount and a merchant is still an OTP`() {
        val otp = "482913 is your OTP for a txn of INR 1,299.00 at TRENDORA on your Zenora Bank card ending 8440. " +
            "Valid for 5 mins. Never share your OTP with anyone."
        assertEquals(MessageClass.OTP, classOf(otp))
    }

    @Test
    fun `money that will move is a mandate notice, not a transaction`() {
        val notice = "Reminder: Rs.199.00 will be debited from your Zenora Bank A/c XX8744 on 14/04/26 " +
            "towards STREAMLY."
        assertEquals(MessageClass.MANDATE, classOf(notice))
    }

    @Test
    fun `statements, dues, collect requests and balance enquiries move no money`() {
        assertEquals(
            MessageClass.STATEMENT_GENERATED,
            classOf("Your Kestrel Bank Credit Card XX2376 payment of Rs.28,373 is due on 30-May-26. Ignore if paid."),
        )
        val collect = "rideroo@kestrel has requested Rs.214.00 via UPI. Approve or decline in your app."
        assertEquals(MessageClass.COLLECT_REQUEST, classOf(collect))
        val balance = "Avl Bal in your Zenora Bank A/c XX8744 as on 20-03-26 is INR 46,536.97."
        assertEquals(MessageClass.BALANCE_INFO, classOf(balance))
    }

    @Test
    fun `notices that name money the bank never moved, or already reported, are not transactions`() {
        val notices = mapOf(
            "BANK_CORRECTION" to "Dear Customer, transaction alerts for A/c XX5521 debited on 18-03-26 were resent " +
                "in error due to a technical issue. Please disregard them. -Zenora Bank",
            "INVESTMENT_NOTICE" to "Dear Investor, your SIP of Rs.5,000.00 in Northwind Flexi Cap Fund, Folio " +
                "No 1234567/89, has been processed at NAV 45.67. Units allotted: 109.48.",
            "PENDING_REFUND" to "Your payment of Rs.450 for order 4821 was not completed. Any amount debited " +
                "will get refunded to your source account in 5-7 working days.",
            "GOVERNMENT_NOTICE" to "PUC certificate for vehicle KA00XX0000 issued on 18-03-26, fee Rs.120 paid. " +
                "Valid till 17-09-26.",
        )
        notices.forEach { (rule, body) ->
            val classification = classifier.classify(sms(body))
            assertEquals(body, MessageClass.OTHER to rule, classification.messageClass to classification.rule)
            assertTrue(classification.certain)
        }
    }

    @Test
    fun `bank alerts whose payee only sounds like a notice stay transactions`() {
        listOf(
            upi("120.00", "CITY PUC CENTRE"),
            upi("80.00", "NAV DURGA STORES"),
            "PAYMENT ALERT! INR 5,000.00 deducted from HDFC Bank A/C No 5521 towards NORTHWIND MUTUAL FUND " +
                "UMRN: HDFC0000000000123456",
        ).forEach { assertEquals(it, MessageClass.TRANSACTION, classOf(it, "AD-HDFCBK-S")) }
    }

    @Test
    fun `scams are flagged before anything else`() {
        listOf(
            "Rs.4,999 has been credited to your account by mistake. Kindly return it to +91 5569267112.",
            "Dear customer your Zenora Bank account will be BLOCKED today. Update your KYC now.",
            "Please share your OTP with our executive to receive the refund of Rs.500",
        ).forEach { assertEquals(it, MessageClass.SCAM, classOf(it)) }
        assertEquals(MessageClass.SCAM, classOf("Your account is under review, call +91 5569267112", "+915546407684"))
    }

    @Test
    fun `a transaction needs an amount and a money verb`() {
        val debit = classifier.classify(sms(TestMessages.upiDebit("292.00", "46536.97")))
        assertEquals(MessageClass.TRANSACTION, debit.messageClass)
        assertNull(debit.outcome)
        val promo = "Flat 10% cashback up to ₹500 on Trendora with your card. Offer valid till 30-Mar-26."
        assertEquals(MessageClass.PROMO, classOf(promo))
    }

    @Test
    fun `failed and reversed payments are transactions with an outcome`() {
        val failed = classifier.classify(
            sms(
                "UPI txn of Rs 209.00 from A/c X8744 to TIFFINTRAIL on 23Jan26 has FAILED. " +
                    "Amount debited, if any, will be reversed within 5 working days.",
            ),
        )
        assertEquals(MessageClass.TRANSACTION to TxnOutcome.FAILED, failed.messageClass to failed.outcome)
        val reversed = classifier.classify(
            sms("Rs.209.00 reversed to your A/c XX8744 on 25/01/26 against failed UPI txn Ref 602314878984."),
        )
        assertEquals(MessageClass.TRANSACTION to TxnOutcome.REVERSAL, reversed.messageClass to reversed.outcome)
    }

    @Test
    fun `an unknown message is uncertain, and flagged when it may be a transaction`() {
        val maybe = classifier.classify(sms("A/C X1561 debited by 332.0 on date 20Jan26 trf to BHOOKH EXPRESS"))
        assertEquals(MessageClass.OTHER, maybe.messageClass)
        assertTrue(!maybe.certain && maybe.mayBeTransaction)
        val other = classifier.classify(sms("Our branch will be closed on Saturday."))
        assertFalse(other.certain || other.mayBeTransaction)
    }

    private fun upi(amount: String, payee: String) = listOf(
        "Sent Rs.$amount",
        "From HDFC Bank A/C *5521",
        "To $payee",
        "On 18/03/26",
        "Ref 600712345678",
        "Not You?",
    )
        .joinToString("\n")
}
