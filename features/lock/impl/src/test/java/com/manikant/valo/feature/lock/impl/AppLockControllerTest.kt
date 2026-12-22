package com.manikant.valo.feature.lock.impl

import com.manikant.valo.core.datastore.AppLockSettings
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.feature.lock.api.AppLockState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppLockControllerTest {

    private var clock = 0L

    /** Reads the setting at once, so each test starts after the first read. */
    private fun TestScope.controller(prefs: FakePreferences) = AppLockController(
        preferences = prefs,
        scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
        now = { clock },
    )

    private fun on(timeout: LockTimeout) = FakePreferences(AppLockSettings(enabled = true, timeout = timeout))

    @Test
    fun `checking until the setting is read, then locked on a cold start with app lock on`() = runTest {
        val prefs = on(LockTimeout.Immediately)
        val lock = AppLockController(prefs, backgroundScope, now = { clock })
        assertEquals(AppLockState.Checking, lock.state.value)
        lock.awaitFirstRead()
        assertEquals(AppLockState.Locked, lock.state.value)
    }

    @Test
    fun `with app lock off Valo opens, and leaving it never locks`() = runTest {
        val lock = controller(FakePreferences())
        assertEquals(AppLockState.Unlocked, lock.state.value)
        lock.onBackground()
        clock += 10 * 60_000L
        lock.onForeground()
        assertEquals(AppLockState.Unlocked, lock.state.value)
    }

    @Test
    fun `Immediately locks as soon as Valo goes to the background`() = runTest {
        val lock = controller(on(LockTimeout.Immediately))
        lock.unlock()
        lock.onBackground()
        assertEquals(AppLockState.Locked, lock.state.value)
    }

    @Test
    fun `one minute locks only after a full minute away`() = runTest {
        val lock = controller(on(LockTimeout.OneMinute))
        lock.unlock()

        lock.onBackground()
        assertEquals(AppLockState.Unlocked, lock.state.value)
        clock += 59_999L
        lock.onForeground()
        assertEquals(AppLockState.Unlocked, lock.state.value)

        lock.onBackground()
        clock += 60_000L
        lock.onForeground()
        assertEquals(AppLockState.Locked, lock.state.value)
    }

    @Test
    fun `time spent in the system's unlock screen while locked never counts`() = runTest {
        val lock = controller(on(LockTimeout.FiveMinutes))
        // Locked: the screen-lock PIN screen is another app, so Valo goes to the background.
        lock.onBackground()
        clock += 10 * 60_000L
        lock.unlock()
        lock.onForeground()
        assertEquals(AppLockState.Unlocked, lock.state.value)
    }

    @Test
    fun `turning app lock off unlocks, turning it on keeps the session open`() = runTest {
        val prefs = on(LockTimeout.Immediately)
        val lock = controller(prefs)
        prefs.setAppLockEnabled(false)
        assertEquals(AppLockState.Unlocked, lock.state.value)
        prefs.setAppLockEnabled(true)
        assertEquals(AppLockState.Unlocked, lock.state.value)
        lock.onBackground()
        assertEquals(AppLockState.Locked, lock.state.value)
    }

    @Test
    fun `changing the timeout or screenshots setting doesn't lock or unlock`() = runTest {
        val prefs = on(LockTimeout.Immediately)
        val lock = controller(prefs)
        prefs.setLockTimeout(LockTimeout.FiveMinutes)
        prefs.setBlockScreenshots(false)
        assertEquals(AppLockState.Locked, lock.state.value)
        assertEquals(false, lock.settings.value?.blockScreenshots)
    }
}
