package com.manikant.valo.domain.ingest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScamDetectorTest {

    private val detector = ScamDetector()

    @Test
    fun `known scam patterns are named by their rule`() {
        assertEquals("scam-kyc", detector.rule("Your KYC has expired, your account will be blocked. Update now"))
        assertEquals("scam-prize", detector.rule("Congratulations! You won a lucky draw prize of 25,00,000"))
        assertEquals("scam-remote-access", detector.rule("Install AnyDesk so our agent can help with your refund"))
        assertEquals("scam-share-secret", detector.rule("Please share the OTP with our executive to stop the charge"))
    }

    @Test
    fun `an ordinary message, or one that says never share an OTP, is no scam`() {
        assertNull(detector.rule("Your card statement is ready. Never share your OTP with anyone."))
        assertNull(detector.rule("Lunch at 1?"))
    }

    @Test
    fun `money talk from a phone number with a link is a scam`() {
        assertEquals(
            "scam-phone-sender",
            detector.rule("Refund pending, claim at http://refund.example/x", fromPhone = true),
        )
        assertNull(detector.rule("Refund pending, claim at http://refund.example/x"))
    }

    @Test
    fun `newer scam kinds are caught, worded unlike the eval set`() {
        val expected = mapOf(
            "Your gas connection will be cut by 8 pm today, pay the pending dues now" to "scam-disconnection",
            "A courier with your name is held at the airport. Pay the clearance charge to release it" to "scam-parcel",
            "Part-time job: rate products online and get paid Rs 800 per task" to "scam-task-job",
            "Earn Rs 1,500 per day by liking posts" to "scam-task-job",
            "Your SIM card will be deactivated tonight. Reply with the code we sent you" to "scam-sim",
            "To receive the Rs 2,000 refund, enter your UPI PIN in the request" to "scam-pin-to-receive",
            "You can claim the cashback when you type your PIN" to "scam-pin-to-receive",
            "Your loyalty points lapse at midnight! Redeem now: http://points.example/r" to "scam-reward-points",
            "Join our trading club for guaranteed returns of 5% a week" to "scam-investment",
            "Refund of Rs 3,120 is ready. Update your bank details at http://refund-desk.example/u" to
                "scam-refund-link",
            "This is the cyber crime branch. A warrant is out in your name; stay on the video call" to "scam-arrest",
        )
        expected.forEach { (text, rule) -> assertEquals(text, rule, detector.rule(text)) }
    }

    @Test
    fun `real messages that share words with the new rules are no scam`() {
        listOf(
            "Your parcel has been delivered. Rate your experience in the app.",
            "You never need to enter your UPI PIN to receive money.",
            "Rs 450 credited to A/c XX1234 as refund from Bazaarly. Avl Bal Rs 9,200",
            "You earned 120 reward points on your last purchase.",
            "Your SIM recharge of Rs 299 is successful.",
            "Your power bill of Rs 1,240 is generated. Pay by 12 Mar.",
        ).forEach { assertNull(it, detector.rule(it)) }
    }
}
