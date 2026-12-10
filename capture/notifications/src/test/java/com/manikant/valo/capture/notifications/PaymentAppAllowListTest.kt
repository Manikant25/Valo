package com.manikant.valo.capture.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fictional package ids except where the shipped default list itself is checked. */
class PaymentAppAllowListTest {

    private val kestrelBank = "com.example.kestrelbank"
    private val payKite = "com.example.paykite"
    private val allowList = PaymentAppAllowList(setOf(kestrelBank, payKite))

    @Test
    fun `allows listed bank and UPI apps`() {
        assertTrue(allowList.isAllowed(kestrelBank, defaultSmsPackage = null))
        assertTrue(allowList.isAllowed(payKite, defaultSmsPackage = "com.google.android.apps.messaging"))
    }

    @Test
    fun `ignores every app not on the list`() {
        assertFalse(allowList.isAllowed("com.example.chat", defaultSmsPackage = null))
        assertFalse(allowList.isAllowed("com.example.kestrelbank.beta", defaultSmsPackage = null))
        assertFalse(allowList.isAllowed("", defaultSmsPackage = null))
    }

    @Test
    fun `never reads an SMS app, even one added to the list`() {
        val withSms = PaymentAppAllowList(setOf(kestrelBank, "com.google.android.apps.messaging", "com.android.mms"))
        assertFalse(withSms.isAllowed("com.google.android.apps.messaging", defaultSmsPackage = null))
        assertFalse(withSms.isAllowed("com.android.mms", defaultSmsPackage = null))
        assertFalse("com.android.mms" in withSms.packages)
    }

    @Test
    fun `never reads the device's default SMS app, even an unknown one`() {
        val list = PaymentAppAllowList(setOf(kestrelBank, "com.example.smsplus"))
        assertFalse(list.isAllowed("com.example.smsplus", defaultSmsPackage = "com.example.smsplus"))
        assertTrue(list.isAllowed(kestrelBank, defaultSmsPackage = "com.example.smsplus"))
    }

    @Test
    fun `the shipped list has well-formed package ids and no SMS apps`() {
        val packageId = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
        val defaults = PaymentAppAllowList.DEFAULT_PACKAGES
        assertTrue(defaults.isNotEmpty())
        defaults.forEach { assertTrue(it, packageId.matches(it)) }
        assertTrue(defaults.intersect(PaymentAppAllowList.KNOWN_SMS_APPS).isEmpty())
        assertTrue(PaymentAppAllowList().packages == defaults)
    }
}
