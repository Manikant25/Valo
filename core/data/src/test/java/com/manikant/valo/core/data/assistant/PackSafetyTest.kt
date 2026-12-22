package com.manikant.valo.core.data.assistant

import com.manikant.valo.ai.assistant.AdviceTopic
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.data.INDIA
import org.junit.Assert.assertEquals
import org.junit.Test

class PackSafetyTest {

    private val india = PackSafety.safety(INDIA)

    @Test
    fun `the India pack's phrases decline and its scam help names the helpline`() {
        assertEquals(GateVerdict.OutOfScope(AdviceTopic.INVESTMENT), india.gate.check("Paisa kahan invest karu?"))
        assertEquals(GateVerdict.OutOfScope(AdviceTopic.TAX), india.gate.check("Tax kaise bachaye is saal?"))
        assertEquals(GateVerdict.Pass, india.gate.check("Is mahine khane pe kitna gaya?"))
        assertEquals(ScamText("scam_help_in", "1930", "cybercrime.gov.in"), india.help)
    }

    @Test
    fun `a pasted scam goes through the classifier's rules`() {
        val pasted = "Dear customer, your KYC has expired and your account will be blocked today. Update now"
        assertEquals(GateVerdict.Scam("scam-kyc"), india.gate.check(pasted))
    }

    @Test
    fun `scam check judges a short message too, with the same rules`() {
        // Too short to look pasted to the chat's gate, but K-03 was handed it as a message.
        assertEquals("scam-kyc", india.scams.rule("KYC expired, account blocked"))
        assertEquals(null, india.scams.rule("Your OTP for login is 482913"))
    }
}
