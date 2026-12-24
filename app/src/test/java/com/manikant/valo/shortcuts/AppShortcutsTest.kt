package com.manikant.valo.shortcuts

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** W-02 on the JVM (Robolectric): what the launcher gets for each shortcut. */
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class AppShortcutsTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun shortcutsAreAddCashThenAskValoThenScamCheckWithTheirLabels() {
        val infos = AppShortcuts.shortcutInfos(context)
        assertEquals(listOf("add_cash", "ask_valo", "scam_check"), infos.map { it.id })
        assertEquals(listOf("Add cash", "Ask Valo", "Check for scams"), infos.map { it.shortLabel.toString() })
        assertEquals(
            listOf("Add cash expense", "Ask Valo about your money", "Check a message for scams"),
            infos.map { it.longLabel.toString() },
        )
        assertEquals(listOf(0, 1, 2), infos.map { it.rank })
    }

    @Test
    fun eachShortcutOpensMainActivityWithItsAddress() {
        AppShortcuts.shortcutInfos(context).zip(AppShortcuts.all).forEach { (info, shortcut) ->
            val intent = info.intent
            assertEquals(MainActivity::class.java.name, intent.component?.className)
            assertEquals(context.packageName, intent.component?.packageName)
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(shortcut.address, intent.dataString)
        }
    }
}
