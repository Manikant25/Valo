package com.manikant.valo.capture.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fictional package ids and synthetic notifications only. */
class ChoiceGateTest {

    private val kestrelBank = "com.example.kestrelbank"
    private val payKite = "com.example.paykite"
    private val walletOwl = "com.example.walletowl"
    private val chat = "com.example.chat"
    private val sms = "com.example.smsplus"

    private val passed = mutableListOf<String>()
    private val gate =
        ChoiceGate(PaymentAppAllowList(setOf(kestrelBank, payKite)), { sms }) { passed += it.packageName }

    private fun posted(packageName: String) = PostedNotification(
        packageName = packageName,
        title = "Synthetic",
        text = "A synthetic alert",
        bigText = null,
        lines = emptyList(),
        whenMillis = 1_000L,
        postTimeMillis = 1_000L,
        isSummaryOrOngoing = false,
    )

    @Test
    fun `known apps are read and everything else is ignored by default`() {
        gate.onChoice(NotificationAppChoice())
        assertTrue(gate.mayCopy(kestrelBank))
        assertFalse(gate.mayCopy(chat))
        assertFalse(gate.mayCopy(sms))
        listOf(kestrelBank, chat, payKite).forEach { gate.onPosted(posted(it)) }
        assertEquals(listOf(kestrelBank, payKite), passed)
    }

    @Test
    fun `an app the user turned off is never read`() {
        gate.onChoice(NotificationAppChoice(removed = setOf(payKite)))
        assertFalse(gate.mayCopy(payKite))
        gate.onPosted(posted(payKite))
        assertTrue(passed.isEmpty())
    }

    @Test
    fun `an app the user added is read, an SMS app never`() {
        gate.onChoice(NotificationAppChoice(added = setOf(walletOwl, sms)))
        assertTrue(gate.mayCopy(walletOwl))
        assertFalse("the default SMS app, even if added", gate.mayCopy(sms))
        gate.onPosted(posted(walletOwl))
        gate.onPosted(posted(sms))
        assertEquals(listOf(walletOwl), passed)
    }

    @Test
    fun `before the choice is read known apps are held, then checked against it`() {
        // A cold start: the listener connects before the stored choice has been read.
        assertTrue(gate.mayCopy(kestrelBank))
        assertFalse("added apps wait until the choice is known", gate.mayCopy(walletOwl))
        gate.onPosted(posted(kestrelBank))
        gate.onPosted(posted(payKite))
        assertTrue("nothing passes before the choice is read", passed.isEmpty())

        gate.onChoice(NotificationAppChoice(removed = setOf(payKite)))
        assertEquals(listOf(kestrelBank), passed)
    }

    @Test
    fun `only the newest held notifications are kept`() {
        repeat(100) { gate.onPosted(posted(kestrelBank)) }
        gate.onChoice(NotificationAppChoice())
        assertEquals(64, passed.size)
    }

    @Test
    fun `a changed choice applies to the next notification`() {
        gate.onChoice(NotificationAppChoice())
        gate.onPosted(posted(kestrelBank))
        gate.onChoice(NotificationAppChoice(removed = setOf(kestrelBank)))
        gate.onPosted(posted(kestrelBank))
        assertEquals(listOf(kestrelBank), passed)
    }
}
