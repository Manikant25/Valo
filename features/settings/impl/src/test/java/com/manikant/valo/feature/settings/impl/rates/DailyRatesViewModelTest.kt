package com.manikant.valo.feature.settings.impl.rates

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
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DailyRatesViewModelTest {

    private val preferences = Preferences()
    private val latestDay = MutableStateFlow<LocalDate?>(null)

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the switch starts off, turns on, and the latest rates' day shows once downloaded`() = runTest {
        val viewModel = DailyRatesViewModel(preferences, latestDay)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        assertEquals(DailyRatesUiState(on = false, latestDay = null), viewModel.state.value)

        viewModel.setOn(true)
        val day = LocalDate(2026, 12, 24)
        latestDay.value = day
        assertEquals(DailyRatesUiState(on = true, latestDay = day), viewModel.state.value)
    }

    private class Preferences : AppPreferencesRepository {
        val stored = MutableStateFlow(AppPreferences())
        override val preferences = stored

        override suspend fun setDailyRates(enabled: Boolean) = stored.update { it.copy(dailyRates = enabled) }

        override suspend fun setReadAnswersAloud(enabled: Boolean) = stored.update {
            it.copy(readAnswersAloud = enabled)
        }

        override suspend fun setTheme(theme: ThemePreference) = Unit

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
