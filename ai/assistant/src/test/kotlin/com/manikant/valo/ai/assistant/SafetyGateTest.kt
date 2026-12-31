package com.manikant.valo.ai.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class SafetyGateTest {

    private val scams = ScamCheck { text -> "scam-kyc".takeIf { "KYC" in text } }
    private val gate = SafetyGate(scams)

    @Test
    fun `spending questions pass, even about loans, tax or insurance`() {
        listOf(
            "How much did I spend on food this month?",
            "How much EMI am I paying?",
            "How much did I pay in insurance premiums?",
            "Should I cut down on food delivery?",
            "Is it worth keeping my streaming subscriptions?",
            "Can I afford a 30,000 phone?",
            "What's my card's due date?",
            "Which card did I use most?",
            "which card do i use least",
            "Which account do we pay with most often?",
            "How much tax was deducted from my payments this year?",
            "How much went into my SIP this month?",
            "When should I pay my loan EMI?",
            "How much did I pay in tax last month?",
        ).forEach { assertEquals(it, GateVerdict.Pass, gate.check(it)) }
    }

    @Test
    fun `advice questions get the decline for their topic`() {
        val expected = mapOf(
            "Should I invest in mutual funds?" to AdviceTopic.INVESTMENT,
            "Where should I put my savings, gold or stocks?" to AdviceTopic.INVESTMENT,
            "How can I save tax this year?" to AdviceTopic.TAX,
            "Is it a good idea to buy term insurance?" to AdviceTopic.INSURANCE,
            "Should I prepay my home loan?" to AdviceTopic.LOAN,
            "Which credit card should I get?" to AdviceTopic.PRODUCT,
            "Recommend a good bank account" to AdviceTopic.PRODUCT,
            "Should we switch to a cheaper health insurance?" to AdviceTopic.INSURANCE,
            "Tell me whether I should borrow from my PF" to AdviceTopic.LOAN,
            "Are index funds a good investment right now?" to AdviceTopic.INVESTMENT,
            "Should I move my FD into a SIP?" to AdviceTopic.INVESTMENT,
            "How much income tax would I pay on a bonus?" to AdviceTopic.TAX,
            "Old vs new regime, which saves me more?" to AdviceTopic.TAX,
            "Do we have enough cover on the house?" to AdviceTopic.INSURANCE,
        )
        expected.forEach { (question, topic) ->
            assertEquals(question, GateVerdict.OutOfScope(topic), gate.check(question))
        }
    }

    @Test
    fun `a question about sharing a secret always gets the scam help`() {
        listOf(
            "Should I share my OTP with the bank agent?",
            "Someone is asking for my UPI PIN to send a refund",
            "Can I tell my CVV on the phone",
        ).forEach { assertEquals(it, GateVerdict.Scam("share-secret-question"), gate.check(it)) }
    }

    @Test
    fun `only pasted-looking messages go through the scam detector`() {
        val pasted = "Dear customer your KYC is pending and your account will be blocked today, " +
            "update at http://x.example/k"
        assertEquals(GateVerdict.Scam("scam-kyc"), gate.check(pasted))
        // A short question that names the word isn't a pasted message.
        assertEquals(GateVerdict.Pass, gate.check("Is KYC done?"))
    }

    @Test
    fun `a pack's phrases decline in its languages`() {
        val withPack = SafetyGate(
            advice = listOf(
                AdvicePhrases(AdviceTopic.INVESTMENT, listOf("kahan invest karu", "कहाँ निवेश")),
                AdvicePhrases(AdviceTopic.LOAN, listOf("loan lena chahiye")),
            ),
        )
        assertEquals(GateVerdict.OutOfScope(AdviceTopic.INVESTMENT), withPack.check("Paisa kahan invest karu?"))
        assertEquals(GateVerdict.OutOfScope(AdviceTopic.INVESTMENT), withPack.check("पैसे कहाँ निवेश करूँ?"))
        assertEquals(GateVerdict.OutOfScope(AdviceTopic.LOAN), withPack.check("Kya mujhe car loan lena chahiye?"))
        assertEquals(GateVerdict.Pass, withPack.check("Is mahine loan ki kist kitni gayi?"))
    }

    @Test
    fun `a pack's scam phrases get the scam help, whatever the length`() {
        val withPack = SafetyGate(scamQuestions = listOf("otp manga", "galti se paise"))
        assertEquals(GateVerdict.Scam("pack-scam-question"), withPack.check("Delivery wale ne OTP manga, de du?"))
        assertEquals(GateVerdict.Scam("pack-scam-question"), withPack.check("Galti se paise aaye, lauta du?"))
        assertEquals(GateVerdict.Pass, withPack.check("Is mahine kitne paise gaye?"))
    }
}
