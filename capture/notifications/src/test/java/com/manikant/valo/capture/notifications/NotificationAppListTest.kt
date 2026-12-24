package com.manikant.valo.capture.notifications

import com.manikant.valo.core.model.NotificationApp
import org.junit.Assert.assertEquals
import org.junit.Test

/** Fictional package ids and app names only. */
class NotificationAppListTest {

    private val kestrelBank = "com.example.kestrelbank"
    private val payKite = "com.example.paykite"
    private val notInstalled = "com.example.otterbank"
    private val walletOwl = "com.example.walletowl"
    private val chat = "com.example.chat"
    private val sms = "com.example.smsplus"
    private val knownSms = "com.google.android.apps.messaging"

    private val allowList = PaymentAppAllowList(setOf(kestrelBank, payKite, notInstalled))

    /** What the package manager can name: installed known apps, and apps that posted. */
    private val labels = mapOf(
        kestrelBank to "Kestrel Bank",
        payKite to "PayKite",
        walletOwl to "Wallet Owl",
        chat to "Chat",
    )

    private fun list(choice: NotificationAppChoice) = notificationAppList(allowList, choice, sms, labels::get)

    @Test
    fun `installed known apps are listed and read by default, missing ones left out`() {
        assertEquals(
            listOf(
                NotificationApp(kestrelBank, "Kestrel Bank", known = true, read = true),
                NotificationApp(payKite, "PayKite", known = true, read = true),
            ),
            list(NotificationAppChoice()),
        )
    }

    @Test
    fun `apps that posted are offered but not read until added`() {
        val choice = NotificationAppChoice(seen = setOf(chat, walletOwl, kestrelBank, sms, knownSms))
        val others = list(choice).filterNot { it.known }
        assertEquals(
            listOf(
                NotificationApp(chat, "Chat", known = false, read = false),
                NotificationApp(walletOwl, "Wallet Owl", known = false, read = false),
            ),
            others,
        )
    }

    @Test
    fun `the user's switches show, added apps first among the others`() {
        val choice =
            NotificationAppChoice(added = setOf(walletOwl), removed = setOf(payKite), seen = setOf(chat, walletOwl))
        assertEquals(
            listOf(
                NotificationApp(kestrelBank, "Kestrel Bank", known = true, read = true),
                NotificationApp(payKite, "PayKite", known = true, read = false),
                NotificationApp(walletOwl, "Wallet Owl", known = false, read = true),
                NotificationApp(chat, "Chat", known = false, read = false),
            ),
            list(choice),
        )
    }

    @Test
    fun `a known app the package manager can't name shows once it has posted`() {
        val apps = list(NotificationAppChoice(seen = setOf(notInstalled)))
        assertEquals(
            NotificationApp(notInstalled, notInstalled, known = true, read = true),
            apps.single {
                it.packageName ==
                    notInstalled
            },
        )
    }

    @Test
    fun `switching a known app turns it off, switching another adds it`() {
        val start = NotificationAppChoice(seen = setOf(chat))
        val off = start.withRead(payKite, read = false, known = true)
        assertEquals(setOf(payKite), off.removed)
        assertEquals(start, off.withRead(payKite, read = true, known = true))

        val added = start.withRead(chat, read = true, known = false)
        assertEquals(setOf(chat), added.added)
        assertEquals(start, added.withRead(chat, read = false, known = false))
    }
}
