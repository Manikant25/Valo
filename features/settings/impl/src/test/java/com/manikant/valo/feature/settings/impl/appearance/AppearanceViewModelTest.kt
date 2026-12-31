package com.manikant.valo.feature.settings.impl.appearance

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.datastore.ThemePreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppearanceViewModelTest {

    private val preferences = Preferences(AppPreferences(theme = ThemePreference.Light))

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun showsTheStoredThemeAndSavesANewChoice() = runTest {
        val viewModel = AppearanceViewModel(preferences)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.theme.collect {} }
        assertEquals(ThemePreference.Light, viewModel.theme.value)

        viewModel.onThemeSelected(ThemePreference.Dark)

        assertEquals(ThemePreference.Dark, preferences.stored.value.theme)
        assertEquals(ThemePreference.Dark, viewModel.theme.value)
    }

    /** The picker's `null` and default states are display-only: only a tap may write the theme. */
    @Test
    fun readingTheThemeNeverWritesIt() = runTest {
        val viewModel = AppearanceViewModel(preferences)
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.theme.collect {} }
        preferences.stored.update { it.copy(theme = ThemePreference.System) }
        collector.cancel()

        assertEquals(emptyList<ThemePreference>(), preferences.themeWrites)
    }

    private class Preferences(initial: AppPreferences) : AppPreferencesRepository {
        val stored = MutableStateFlow(initial)
        val themeWrites = mutableListOf<ThemePreference>()
        override val preferences = stored

        override suspend fun setTheme(theme: ThemePreference) {
            themeWrites += theme
            stored.update { it.copy(theme = theme) }
        }

        override suspend fun setDailyRates(enabled: Boolean) = Unit

        override suspend fun setReadAnswersAloud(enabled: Boolean) = Unit

        override suspend fun setAppLockEnabled(enabled: Boolean) = Unit

        override suspend fun setLockTimeout(timeout: LockTimeout) = Unit

        override suspend fun setBlockScreenshots(enabled: Boolean) = Unit

        override suspend fun setPrivacyMode(enabled: Boolean) = Unit

        override suspend fun setNumberingStyle(style: NumberingStyle?) = Unit

        override suspend fun setRegionPacks(ids: Set<String>?) = Unit

        override suspend fun setHomeCurrency(currency: Currency?) = Unit

        override suspend fun setOnboardingStep(step: OnboardingStep) = Unit

        override suspend fun completeOnboarding() = Unit
    }
}
