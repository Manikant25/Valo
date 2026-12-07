package com.manikant.valo.theme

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
class AppThemeModeTest {

    /** `null` until the "disk read" finishes, like DataStore before its first emission. */
    private val stored = MutableStateFlow<AppPreferences?>(null)

    private val repository = object : AppPreferencesRepository {
        override val preferences = stored.filterNotNull()
        override suspend fun setTheme(theme: ThemePreference) = stored.update { it?.copy(theme = theme) }
        override suspend fun setAppLockEnabled(enabled: Boolean) = Unit
        override suspend fun setLockTimeout(timeout: LockTimeout) = Unit
        override suspend fun setPrivacyMode(enabled: Boolean) = Unit
        override suspend fun setOnboardingStep(step: OnboardingStep) = Unit
        override suspend fun completeOnboarding() = Unit
    }

    @Test
    fun followsTheSystemUntilPreferencesAreRead() = runTest {
        val appTheme = AppThemeMode(repository, backgroundScope)
        runCurrent()

        assertEquals(ThemeMode.System, appTheme.themeMode.value)
    }

    @Test
    fun startupTaskFinishesOnlyAfterTheStoredThemeIsApplied() = runTest {
        val appTheme = AppThemeMode(repository, backgroundScope)
        val task = async { LoadThemeTask(appTheme).run() }
        runCurrent()
        assertFalse(task.isCompleted)

        stored.value = AppPreferences(theme = ThemePreference.Dark)
        runCurrent()

        assertTrue(task.isCompleted)
        assertEquals(ThemeMode.Dark, appTheme.themeMode.value)
    }

    @Test
    fun laterChangesApplyWithoutRestarting() = runTest {
        stored.value = AppPreferences(theme = ThemePreference.Light)
        val appTheme = AppThemeMode(repository, backgroundScope)
        runCurrent()
        assertEquals(ThemeMode.Light, appTheme.themeMode.value)

        repository.setTheme(ThemePreference.Dark)
        runCurrent()

        assertEquals(ThemeMode.Dark, appTheme.themeMode.value)
    }

    @Test
    fun everyPreferenceMapsToItsThemeMode() {
        assertEquals(
            listOf(ThemeMode.System, ThemeMode.Light, ThemeMode.Dark),
            ThemePreference.entries.map { it.toThemeMode() },
        )
    }
}
