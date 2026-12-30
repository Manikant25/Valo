package com.manikant.valo.theme

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.designsystem.theme.ThemeMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DisplayPreferencesTest {

    /** `null` until the "disk read" finishes, like DataStore before its first emission. */
    private val stored = MutableStateFlow<AppPreferences?>(null)

    /** Every setter call, so a test can check that loading never writes. */
    private val writes = mutableListOf<String>()

    private val repository = object : AppPreferencesRepository {
        override val preferences = stored.filterNotNull()
        override suspend fun setTheme(theme: ThemePreference) {
            writes += "theme=$theme"
            stored.update { it?.copy(theme = theme) }
        }
        override suspend fun setAppLockEnabled(enabled: Boolean) {
            writes += "appLock=$enabled"
        }
        override suspend fun setLockTimeout(timeout: LockTimeout) {
            writes += "timeout=$timeout"
        }
        override suspend fun setBlockScreenshots(enabled: Boolean) {
            writes += "blockScreenshots=$enabled"
        }
        override suspend fun setPrivacyMode(enabled: Boolean) {
            writes += "privacy=$enabled"
            stored.update { it?.copy(privacyMode = enabled) }
        }

        override suspend fun setDailyRates(enabled: Boolean) = Unit

        override suspend fun setReadAnswersAloud(enabled: Boolean) = Unit
        override suspend fun setNumberingStyle(style: NumberingStyle?) {
            writes += "numbering=$style"
            stored.update { it?.copy(numberingStyle = style) }
        }
        override suspend fun setRegionPacks(ids: Set<String>?) {
            stored.update { it?.copy(regionPacks = ids) }
        }

        override suspend fun setHomeCurrency(currency: Currency?) {
            stored.update { it?.copy(homeCurrency = currency) }
        }
        override suspend fun setOnboardingStep(step: OnboardingStep) {
            writes += "step=$step"
        }
        override suspend fun completeOnboarding() {
            writes += "onboardingDone"
        }
    }

    @Test
    fun beforeTheFirstReadFollowsTheSystemAndMasksAmounts() = runTest {
        val display = DisplayPreferences(repository, backgroundScope)
        runCurrent()

        assertEquals(ThemeMode.System, display.themeMode.value)
        assertTrue(display.privacyMode.value)
    }

    @Test
    fun startupTaskFinishesOnlyAfterTheStoredValuesAreApplied() = runTest {
        val display = DisplayPreferences(repository, backgroundScope)
        val task = async { LoadDisplayPreferencesTask(display).run() }
        runCurrent()
        assertFalse(task.isCompleted)

        stored.value = AppPreferences(
            theme = ThemePreference.Dark,
            privacyMode = false,
            numberingStyle = NumberingStyle.International,
        )
        runCurrent()

        assertTrue(task.isCompleted)
        assertEquals(ThemeMode.Dark, display.themeMode.value)
        assertFalse(display.privacyMode.value)
        assertEquals(NumberingStyle.International, display.numberingStyle.value)
    }

    @Test
    fun laterChangesApplyWithoutRestarting() = runTest {
        stored.value = AppPreferences(theme = ThemePreference.Light)
        val display = DisplayPreferences(repository, backgroundScope)
        runCurrent()
        assertEquals(ThemeMode.Light, display.themeMode.value)

        repository.setTheme(ThemePreference.Dark)
        repository.setPrivacyMode(true)
        runCurrent()

        assertEquals(ThemeMode.Dark, display.themeMode.value)
        assertTrue(display.privacyMode.value)
    }

    /** The pre-read defaults (System, masked) are display-only and must never reach the disk. */
    @Test
    fun loadingNeverWritesPreferences() = runTest {
        val display = DisplayPreferences(repository, backgroundScope)
        val task = async { LoadDisplayPreferencesTask(display).run() }
        runCurrent()
        stored.value = AppPreferences(theme = ThemePreference.Light, privacyMode = false)
        runCurrent()

        assertTrue(task.isCompleted)
        assertEquals(emptyList<String>(), writes)
    }

    @Test
    fun everyPreferenceMapsToItsThemeMode() {
        assertEquals(
            listOf(ThemeMode.System, ThemeMode.Light, ThemeMode.Dark),
            ThemePreference.entries.map { it.toThemeMode() },
        )
    }
}
