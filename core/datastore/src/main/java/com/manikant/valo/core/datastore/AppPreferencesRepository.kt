package com.manikant.valo.core.datastore

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Reads and writes [AppPreferences]. Disk access happens on DataStore's own IO dispatcher, so
 * callers may collect and call the setters from the main thread.
 */
@Suppress("TooManyFunctions") // One setter per setting.
interface AppPreferencesRepository {

    /** The stored preferences, then every change. Falls back to defaults if the file can't be read. */
    val preferences: Flow<AppPreferences>

    suspend fun setTheme(theme: ThemePreference)

    suspend fun setAppLockEnabled(enabled: Boolean)

    suspend fun setLockTimeout(timeout: LockTimeout)

    suspend fun setBlockScreenshots(enabled: Boolean)

    suspend fun setPrivacyMode(enabled: Boolean)

    /** `null` clears the choice, so the app follows the device region again. */
    suspend fun setNumberingStyle(style: NumberingStyle?)

    /** `null` clears the choice, so the packs follow the SIM, network and locale country again. */
    suspend fun setRegionPacks(ids: Set<String>?)

    /** `null` clears the choice, so the home currency follows the device region again. */
    suspend fun setHomeCurrency(currency: Currency?)

    suspend fun setDailyRates(enabled: Boolean)

    suspend fun setReadAnswersAloud(enabled: Boolean)

    /** Records the screen to resume at. */
    suspend fun setOnboardingStep(step: OnboardingStep)

    suspend fun completeOnboarding()
}

/** Only the theme, without repeats, so collectors don't recompose when another setting changes. */
val AppPreferencesRepository.theme: Flow<ThemePreference>
    get() = preferences.map { it.theme }.distinctUntilChanged()

/** Only the privacy-mode flag, without repeats. */
val AppPreferencesRepository.privacyMode: Flow<Boolean>
    get() = preferences.map { it.privacyMode }.distinctUntilChanged()

/** Only the daily exchange-rates switch, without repeats. */
val AppPreferencesRepository.dailyRates: Flow<Boolean>
    get() = preferences.map { it.dailyRates }.distinctUntilChanged()

/** Only the chat's "Read answers aloud" switch, without repeats. */
val AppPreferencesRepository.readAnswersAloud: Flow<Boolean>
    get() = preferences.map { it.readAnswersAloud }.distinctUntilChanged()

/** Only the stored numbering style (`null` when unset), without repeats. */
val AppPreferencesRepository.numberingStyle: Flow<NumberingStyle?>
    get() = preferences.map { it.numberingStyle }.distinctUntilChanged()
