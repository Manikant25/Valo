package com.manikant.valo.feature.lock.impl

import android.app.Application
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.datastore.AppLockSettings
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.designsystem.theme.ValoTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.annotation.Config

/**
 * The gate with the real lock module and in-memory preferences. Robolectric's phone has no screen
 * lock, so the lock screen offers "Open Valo" and no prompt opens by itself.
 */
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class AppLockGateTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var prefs: FakePreferences

    private fun show(lock: AppLockSettings) {
        prefs = FakePreferences(lock)
        startKoin {
            modules(module { single<AppPreferencesRepository> { prefs } }, lockModule)
        }
        compose.setContent {
            ValoTheme {
                AppLockGate { Text("Money", Modifier.testTag(CONTENT)) }
            }
        }
    }

    @After
    fun stopGraph() = stopKoin()

    private fun hasNode(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `with app lock off the app shows and the lock screen never does`() {
        show(AppLockSettings(enabled = false))
        compose.waitUntil { hasNode(CONTENT) }
        assertFalse(hasNode(LOCK_TEST_TAG))
    }

    @Test
    fun `with app lock on nothing behind the lock is visible to the screen or to screen readers`() {
        show(AppLockSettings(enabled = true))
        compose.waitUntil { hasNode(LOCK_TEST_TAG) }
        compose.onNodeWithTag(LOCK_BUTTON_TEST_TAG).assertExists()
        assertFalse(hasNode(CONTENT))
    }

    @Test
    fun `a phone without a screen lock can open Valo, which turns app lock off`() {
        show(AppLockSettings(enabled = true))
        compose.waitUntil { hasNode(LOCK_TEST_TAG) }
        compose.onNodeWithText("Open Valo").performClick()
        compose.waitUntil { hasNode(CONTENT) }
        assertFalse(hasNode(LOCK_TEST_TAG))
        assertEquals(false, prefs.stored.value.appLock.enabled)
    }

    @Test
    fun `screenshots are blocked by default and allowed once turned off`() {
        show(AppLockSettings(enabled = false))
        compose.waitUntil { hasNode(CONTENT) }
        assertTrue(secure())
        runBlocking { prefs.setBlockScreenshots(false) }
        compose.waitUntil { !secure() }
    }

    @Test
    fun `with screenshots allowed, app lock on Android 13 and newer leaves screenshots allowed`() {
        // Robolectric runs a recent SDK, where the recent-apps preview is hidden on its own.
        show(AppLockSettings(enabled = true, blockScreenshots = false))
        compose.waitUntil { !secure() }
        compose.onNodeWithTag(LOCK_BUTTON_TEST_TAG).assertExists()
    }

    private fun secure(): Boolean =
        compose.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    private companion object {
        const val CONTENT = "content"
    }
}
