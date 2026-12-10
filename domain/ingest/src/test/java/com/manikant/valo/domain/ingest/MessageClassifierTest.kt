package com.manikant.valo.domain.ingest

import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.domain.ingest.TestMessages.sms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageClassifierTest {

    private val classifier = MessageClassifier()

    private fun classOf(body: String, sender: String = TestMessages.BANK) =
        classifier.classify(sms(body, sender)).messageClass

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
}
