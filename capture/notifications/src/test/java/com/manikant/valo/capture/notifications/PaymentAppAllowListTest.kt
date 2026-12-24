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
    fun `the user's choice turns known apps off and adds others`() {
        val choice = NotificationAppChoice(added = setOf("com.example.walletowl"), removed = setOf(payKite))
        assertTrue(allowList.isAllowed(kestrelBank, defaultSmsPackage = null, choice = choice))
        assertFalse(allowList.isAllowed(payKite, defaultSmsPackage = null, choice = choice))
        assertTrue(allowList.isAllowed("com.example.walletowl", defaultSmsPackage = null, choice = choice))
        assertFalse(allowList.isAllowed("com.example.chat", defaultSmsPackage = null, choice = choice))
    }

    @Test
    fun `an SMS app stays unread even when added`() {
        val choice = NotificationAppChoice(added = setOf("com.android.mms", "com.example.smsplus"))
        assertFalse(allowList.isAllowed("com.android.mms", defaultSmsPackage = null, choice = choice))
        assertFalse(
            allowList.isAllowed("com.example.smsplus", defaultSmsPackage = "com.example.smsplus", choice = choice),
        )
        assertTrue(allowList.isSmsApp("com.example.smsplus", defaultSmsPackage = "com.example.smsplus"))
    }
}
