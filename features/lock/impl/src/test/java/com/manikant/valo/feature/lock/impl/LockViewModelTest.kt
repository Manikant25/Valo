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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The unlock's opening moment (#211): only a real unlock plays it, and leaving ends it. */
@OptIn(ExperimentalCoroutinesApi::class)
class LockViewModelTest {

    private fun TestScope.viewModel(lock: AppLockSettings): Pair<LockViewModel, AppLockController> {
        val prefs = FakePreferences(lock)
        val controller = AppLockController(
            preferences = prefs,
            scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
            now = { 0L },
        )
        return LockViewModel(controller, prefs) to controller
    }

    @Test
    fun `a successful unlock opens Valo and plays the opening until the screen is done`() = runTest {
        val (viewModel, controller) = viewModel(AppLockSettings(enabled = true, timeout = LockTimeout.Immediately))
        assertEquals(AppLockState.Locked, controller.state.value)
        viewModel.onOutcome(LockAuthOutcome.Success)
        assertEquals(AppLockState.Unlocked, controller.state.value)
        assertTrue(viewModel.opening.value)
        viewModel.onOpened()
        assertFalse(viewModel.opening.value)
    }

    @Test
    fun `a failed or closed prompt never plays the opening`() = runTest {
        val (viewModel, _) = viewModel(AppLockSettings(enabled = true))
        viewModel.onOutcome(LockAuthOutcome.Dismissed)
        viewModel.onOutcome(LockAuthOutcome.Failed("Too many attempts"))
        assertFalse(viewModel.opening.value)
        assertEquals("Too many attempts", viewModel.message.value)
    }

    @Test
    fun `with app lock off Valo opens without the opening`() = runTest {
        val (viewModel, controller) = viewModel(AppLockSettings(enabled = false))
        assertEquals(AppLockState.Unlocked, controller.state.value)
        assertFalse(viewModel.opening.value)
    }

    @Test
    fun `leaving while it opens ends the opening, so the next lock shows the lock screen as usual`() = runTest {
        val (viewModel, controller) = viewModel(AppLockSettings(enabled = true, timeout = LockTimeout.Immediately))
        viewModel.onOutcome(LockAuthOutcome.Success)
        viewModel.onBackground()
        assertFalse(viewModel.opening.value)
        assertEquals(AppLockState.Locked, controller.state.value)
    }
}
