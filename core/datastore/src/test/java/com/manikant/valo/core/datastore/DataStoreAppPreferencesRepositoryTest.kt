package com.manikant.valo.core.datastore

import androidx.datastore.preferences.core.edit
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DataStoreAppPreferencesRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val file: File get() = File(tmp.root, "test.preferences_pb")

    private fun TestScope.repository() =
        DataStoreAppPreferencesRepository(createAppPreferencesDataStore(backgroundScope) { file })

    @Test
    fun freshInstallSeesDefaults() = runTest {
        assertEquals(AppPreferences(), repository().preferences.first())
    }

    @Test
    fun aDebugBuildStartsWithLockAndScreenshotBlockingOffAndKeepsItsOwnChoice() = runTest {
        // One file, as on a phone where a debug build is installed over data a release build wrote.
        val store = createAppPreferencesDataStore(backgroundScope) { file }
        val release = DataStoreAppPreferencesRepository(store)
        val debug = DataStoreAppPreferencesRepository(store, debugBuild = true)
        release.setAppLockEnabled(true)
        release.setBlockScreenshots(true)

        assertEquals(AppLockSettings(enabled = false, blockScreenshots = false), debug.preferences.first().appLock)

        debug.setAppLockEnabled(true)
        debug.setBlockScreenshots(true)
        assertEquals(AppLockSettings(enabled = true, blockScreenshots = true), debug.preferences.first().appLock)

        debug.setAppLockEnabled(false)
        debug.setBlockScreenshots(false)
        assertEquals(AppLockSettings(enabled = false, blockScreenshots = false), debug.preferences.first().appLock)
        assertEquals(AppLockSettings(enabled = true, blockScreenshots = true), release.preferences.first().appLock)
    }

    @Test
    fun everySetterIsReadBack() = runTest {
        val repo = repository()

        repo.setTheme(ThemePreference.Dark)
        repo.setAppLockEnabled(true)
        repo.setLockTimeout(LockTimeout.FiveMinutes)
        repo.setBlockScreenshots(false)
        repo.setPrivacyMode(true)
        repo.setNumberingStyle(NumberingStyle.International)
        repo.setHomeCurrency(Currency.of("KWD"))
        repo.setOnboardingStep(OnboardingStep.Permissions)

        assertEquals(
            AppPreferences(
                theme = ThemePreference.Dark,
                appLock = AppLockSettings(enabled = true, timeout = LockTimeout.FiveMinutes, blockScreenshots = false),
                privacyMode = true,
                numberingStyle = NumberingStyle.International,
                homeCurrency = Currency.of("KWD"),
                onboarding = OnboardingProgress(currentStep = OnboardingStep.Permissions, completed = false),
            ),
            repo.preferences.first(),
        )
        assertEquals(ThemePreference.Dark, repo.theme.first())
        assertEquals(true, repo.privacyMode.first())
        assertEquals(NumberingStyle.International, repo.numberingStyle.first())
    }

    @Test
    fun regionPacksAreAChoiceOnceSetEvenWhenEmpty() = runTest {
        val repo = repository()
        assertEquals(null, repo.preferences.first().regionPacks)

        repo.setRegionPacks(setOf("in", "ke"))
        assertEquals(setOf("in", "ke"), repo.preferences.first().regionPacks)

        repo.setRegionPacks(emptySet())
        assertEquals(emptySet<String>(), repo.preferences.first().regionPacks)

        repo.setRegionPacks(null)
        assertEquals(null, repo.preferences.first().regionPacks)
    }

    @Test
    fun clearingTheNumberingStyleFollowsTheDeviceAgain() = runTest {
        val repo = repository()
        repo.setNumberingStyle(NumberingStyle.Indian)
        assertEquals(NumberingStyle.Indian, repo.numberingStyle.first())

        repo.setNumberingStyle(null)

        assertEquals(null, repo.numberingStyle.first())
    }

    @Test
    fun theHomeCurrencyIsUnsetUntilChosenAndCanBeCleared() = runTest {
        val repo = repository()
        assertEquals(null, repo.preferences.first().homeCurrency)

        repo.setHomeCurrency(Currency.EUR)
        assertEquals(Currency.EUR, repo.preferences.first().homeCurrency)

        repo.setHomeCurrency(null)
        assertEquals(null, repo.preferences.first().homeCurrency)
    }

    @Test
    fun dailyRatesStayOffUntilTurnedOn() = runTest {
        val repo = repository()
        assertEquals(false, repo.dailyRates.first())

        repo.setDailyRates(true)
        assertEquals(true, repo.dailyRates.first())

        repo.setDailyRates(false)
        assertEquals(false, repo.preferences.first().dailyRates)
    }

    @Test
    fun readingAnswersAloudStaysOffUntilTurnedOn() = runTest {
        val repo = repository()
        assertEquals(false, repo.readAnswersAloud.first())

        repo.setReadAnswersAloud(true)
        assertEquals(true, repo.readAnswersAloud.first())

        repo.setReadAnswersAloud(false)
        assertEquals(false, repo.preferences.first().readAnswersAloud)
    }

    @Test
    fun completingOnboardingMovesToTheLastStep() = runTest {
        val repo = repository()
        repo.setOnboardingStep(OnboardingStep.AboutYou)

        repo.completeOnboarding()

        assertEquals(OnboardingProgress(OnboardingStep.Done, completed = true), repo.preferences.first().onboarding)
    }

    @Test
    fun valuesSurviveAProcessRestart() = runTest {
        val firstScope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val first = DataStoreAppPreferencesRepository(createAppPreferencesDataStore(firstScope) { file })
        first.setTheme(ThemePreference.Light)
        first.setOnboardingStep(OnboardingStep.Import)
        // DataStore allows one active instance per file, like one process.
        firstScope.coroutineContext[Job]!!.cancelAndJoin()

        val reopened = repository().preferences.first()

        assertEquals(ThemePreference.Light, reopened.theme)
        assertEquals(OnboardingStep.Import, reopened.onboarding.currentStep)
    }

    @Test
    fun unknownStoredValuesFallBackToDefaults() = runTest {
        val dataStore = createAppPreferencesDataStore(backgroundScope) { file }
        dataStore.edit {
            it[DataStoreAppPreferencesRepository.Keys.THEME] = "sepia"
            it[DataStoreAppPreferencesRepository.Keys.LOCK_TIMEOUT] = "1h"
            it[DataStoreAppPreferencesRepository.Keys.ONBOARDING_STEP] = "O-99"
            it[DataStoreAppPreferencesRepository.Keys.NUMBERING_STYLE] = "roman"
            it[DataStoreAppPreferencesRepository.Keys.HOME_CURRENCY] = "Rs"
        }

        assertEquals(AppPreferences(), DataStoreAppPreferencesRepository(dataStore).preferences.first())
    }

    @Test
    fun corruptFileIsReplacedWithDefaults() = runTest {
        file.writeBytes(byteArrayOf(0x0A, 0x7F, 0x13, 0x00, 0x42))

        val repo = repository()

        assertEquals(AppPreferences(), repo.preferences.first())
        repo.setTheme(ThemePreference.Dark)
        assertEquals(ThemePreference.Dark, repo.theme.first())
    }

    @Test
    fun storageKeysAreUnique() {
        listOf(
            ThemePreference.entries.map { it.storageKey },
            LockTimeout.entries.map { it.storageKey },
            OnboardingStep.entries.map { it.storageKey },
            NumberingStyle.entries.map { it.storageKey },
        ).forEach { keys -> assertEquals(keys.size, keys.toSet().size) }
    }
}
