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
}
