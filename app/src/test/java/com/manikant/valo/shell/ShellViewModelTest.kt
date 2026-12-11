package com.manikant.valo.shell

import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.feature.alerts.api.UnreadAlerts
import com.manikant.valo.theme.DisplayPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModelTest {

    private val preferences = InMemoryAppPreferences(AppPreferences(privacyMode = false))
    private val unread = MutableStateFlow(0)
    private val unreadAlerts = object : UnreadAlerts {
        override val count = unread
    }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** The eye saves privacy mode, and the value every AmountText reads follows. */
    @Test
    fun privacyToggleIsSavedAndReachesTheAmounts() = runTest(UnconfinedTestDispatcher()) {
        val display = DisplayPreferences(preferences, backgroundScope)
        display.awaitFirstRead()
        val viewModel = ShellViewModel(display, preferences, unreadAlerts)
        assertFalse(viewModel.privacyMode.value)

        viewModel.setPrivacyMode(true)

        assertTrue(preferences.stored.value.privacyMode)
        assertTrue(viewModel.privacyMode.value)
        assertTrue(display.privacyMode.value)

        viewModel.setPrivacyMode(false)

        assertFalse(preferences.stored.value.privacyMode)
        assertFalse(viewModel.privacyMode.value)
    }

    @Test
    fun badgeFollowsTheUnreadCount() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = ShellViewModel(DisplayPreferences(preferences, backgroundScope), preferences, unreadAlerts)
        backgroundScope.launch { viewModel.unreadAlerts.collect {} }
        assertEquals(0, viewModel.unreadAlerts.value)

        unread.value = 3

        assertEquals(3, viewModel.unreadAlerts.value)
    }
}
