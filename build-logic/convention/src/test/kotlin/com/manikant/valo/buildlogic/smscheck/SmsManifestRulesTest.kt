package com.manikant.valo.buildlogic.smscheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsManifestRulesTest {

    private fun manifest(vararg body: String) = listOf(
        """<?xml version="1.0" encoding="utf-8"?>""",
        """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.example.valo">""",
        *body,
        "<application />",
        "</manifest>",
    ).joinToString("\n")

    private fun permission(name: String, tag: String = "uses-permission") =
        """<$tag android:name="android.permission.$name" />"""

    private val smsReceiver = """
        <application>
            <receiver android:name=".SmsReceiver" android:permission="android.permission.BROADCAST_SMS">
                <intent-filter><action android:name="android.provider.Telephony.SMS_RECEIVED" /></intent-filter>
            </receiver>
        </application>
    """.trimIndent()

    @Test
    fun playWithoutSmsIsFine() {
        val xml = manifest(permission("POST_NOTIFICATIONS"))
        assertEquals(emptyList<String>(), SmsManifestRules.check(xml, smsAllowed = false))
    }

    @Test
    fun playMustNotDeclareAnySmsPermission() {
        val violations = SmsManifestRules.check(manifest(permission("READ_SMS")), smsAllowed = false)
        assertEquals(1, violations.size)
        assertTrue(violations.single().contains("READ_SMS"))
    }

    @Test
    fun playCheckCoversTheSdk23Tag() {
        val xml = manifest(permission("RECEIVE_SMS", tag = "uses-permission-sdk-23"))
        assertEquals(1, SmsManifestRules.check(xml, smsAllowed = false).size)
    }

    @Test
    fun playMustNotReceiveSms() {
        val violations = SmsManifestRules.check(manifest(smsReceiver), smsAllowed = false)
        assertEquals(1, violations.size)
        assertTrue(violations.single().contains("SMS_RECEIVED"))
    }

    @Test
    fun fullHasExactlyReadAndReceive() {
        val xml = manifest(permission("READ_SMS"), permission("RECEIVE_SMS"), smsReceiver)
        assertEquals(emptyList<String>(), SmsManifestRules.check(xml, smsAllowed = true))
    }

    @Test
    fun fullMustNotSendSms() {
        val xml = manifest(permission("READ_SMS"), permission("RECEIVE_SMS"), permission("SEND_SMS"))
        val violations = SmsManifestRules.check(xml, smsAllowed = true)
        assertEquals(1, violations.size)
        assertTrue(violations.single().contains("SEND_SMS"))
    }

    @Test
    fun fullWithoutTheSmsModuleIsCaught() {
        assertEquals(2, SmsManifestRules.check(manifest(), smsAllowed = true).size)
    }
}
