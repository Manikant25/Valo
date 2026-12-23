package com.manikant.valo.feature.lock.impl

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.datastore.AppLockSettings
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class LockScreensTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `the lock screen shows Valo with the padlock, the title and Unlock, which asks again`() {
        var asks = 0
        compose.setContent {
            ValoTheme {
                LockScreen(LockAction.Unlock, message = "Too many attempts", onUnlock = {
                    asks++
                }, onOpenWithoutScreenLock = {})
            }
        }
        compose.onNodeWithText("Unlock Valo").assertExists()
        compose.onNodeWithTag(LOCK_TEST_TAG).assertExists()
        compose.onNodeWithText("Too many attempts").assertExists()
        compose.onNode(hasContentDescription("Valo, holding a padlock")).assertExists()
        compose.onNodeWithText("Unlock").performClick()
        assertEquals(1, asks)
    }

    @Test
    fun `before the setting is read there is no button`() {
        compose.setContent {
            ValoTheme { LockScreen(LockAction.None, message = null, onUnlock = {}, onOpenWithoutScreenLock = {}) }
        }
        compose.onNodeWithText("Unlock Valo").assertExists()
        compose.onNodeWithTag(LOCK_BUTTON_TEST_TAG).assertDoesNotExist()
    }

    @Test
    fun `security shows the switches, and the timeout only while app lock is on`() {
        var lock by mutableStateOf(AppLockSettings())
        val changes = mutableListOf<String>()
        compose.setContent {
            ValoTheme {
                SecuritySettingsCard(
                    settings = lock,
                    message = null,
                    onAppLockChange = { changes += "lock=$it" },
                    onTimeoutSelected = { changes += "timeout=$it" },
                    onBlockScreenshotsChange = { changes += "screenshots=$it" },
                )
            }
        }
        compose.onNodeWithTag(SECURITY_APP_LOCK_TAG).assertIsOff()
        compose.onNodeWithTag(SECURITY_SCREENSHOTS_TAG).assertIsOn()
        compose.onNodeWithTag("$SECURITY_TIMEOUT_TAG-${LockTimeout.OneMinute.name}").assertDoesNotExist()

        compose.onNodeWithTag(SECURITY_APP_LOCK_TAG).performClick()
        compose.onNodeWithTag(SECURITY_SCREENSHOTS_TAG).performClick()
        lock = AppLockSettings(enabled = true, timeout = LockTimeout.Immediately)
        compose.onNodeWithTag("$SECURITY_TIMEOUT_TAG-${LockTimeout.Immediately.name}").assertIsSelected()
        compose.onNodeWithTag("$SECURITY_TIMEOUT_TAG-${LockTimeout.FiveMinutes.name}").performClick()

        assertEquals(listOf("lock=true", "screenshots=false", "timeout=FiveMinutes"), changes)
    }
}
