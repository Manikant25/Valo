package com.manikant.valo.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.IOException

/**
 * [debugBuild]: the app lock's on/off and "Block screenshots" are kept under their own debug keys
 * ([DebugKeys]), which start absent, so a debug build starts with both off whatever a release build
 * of the same data chose. See `dataStoreModule`.
 */
@Suppress("TooManyFunctions") // One setter per setting.
internal class DataStoreAppPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
    debugBuild: Boolean = false,
) : AppPreferencesRepository {

    private val lockKeys = if (debugBuild) DebugKeys.lockKeys else Keys.lockKeys

    override val preferences: Flow<AppPreferences> = dataStore.data
        // A read error must not crash startup: fall back to defaults and let the user re-choose.
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it.toAppPreferences(lockKeys) }
        .distinctUntilChanged()

    override suspend fun setTheme(theme: ThemePreference) {
        dataStore.edit { it[Keys.THEME] = theme.storageKey }
    }

    override suspend fun setAppLockEnabled(enabled: Boolean) {
        dataStore.edit { it[lockKeys.enabled] = enabled }
    }

    override suspend fun setLockTimeout(timeout: LockTimeout) {
        dataStore.edit { it[Keys.LOCK_TIMEOUT] = timeout.storageKey }
    }

    override suspend fun setBlockScreenshots(enabled: Boolean) {
        dataStore.edit { it[lockKeys.blockScreenshots] = enabled }
    }

    override suspend fun setPrivacyMode(enabled: Boolean) {
        dataStore.edit { it[Keys.PRIVACY_MODE] = enabled }
    }

    override suspend fun setDailyRates(enabled: Boolean) {
        dataStore.edit { it[Keys.DAILY_RATES] = enabled }
    }

    override suspend fun setReadAnswersAloud(enabled: Boolean) {
        dataStore.edit { it[Keys.READ_ANSWERS_ALOUD] = enabled }
    }

    override suspend fun setNumberingStyle(style: NumberingStyle?) {
        dataStore.edit {
            if (style == null) it.remove(Keys.NUMBERING_STYLE) else it[Keys.NUMBERING_STYLE] = style.storageKey
        }
    }

    override suspend fun setRegionPacks(ids: Set<String>?) {
        dataStore.edit {
            if (ids == null) it.remove(Keys.REGION_PACKS) else it[Keys.REGION_PACKS] = ids
        }
    }

    override suspend fun setHomeCurrency(currency: Currency?) {
        dataStore.edit {
            if (currency == null) it.remove(Keys.HOME_CURRENCY) else it[Keys.HOME_CURRENCY] = currency.code
        }
    }

    override suspend fun setOnboardingStep(step: OnboardingStep) {
        dataStore.edit { it[Keys.ONBOARDING_STEP] = step.storageKey }
    }

    override suspend fun completeOnboarding() {
        dataStore.edit {
            it[Keys.ONBOARDING_STEP] = OnboardingStep.Done.storageKey
            it[Keys.ONBOARDING_COMPLETED] = true
        }
    }

    /** Key names are the on-disk format: never rename one without a migration. */
    internal object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val LOCK_TIMEOUT = stringPreferencesKey("app_lock_timeout")
        val BLOCK_SCREENSHOTS = booleanPreferencesKey("block_screenshots")
        val PRIVACY_MODE = booleanPreferencesKey("privacy_mode")
        val NUMBERING_STYLE = stringPreferencesKey("numbering_style")

        /** Region pack ids; an empty set is a choice ("no pack"), an absent key is none made yet. */
        val REGION_PACKS = stringSetPreferencesKey("region_packs")

        /** An ISO 4217 code. */
        val HOME_CURRENCY = stringPreferencesKey("home_currency")
        val DAILY_RATES = booleanPreferencesKey("daily_rates")
        val READ_ANSWERS_ALOUD = booleanPreferencesKey("read_answers_aloud")
        val ONBOARDING_STEP = stringPreferencesKey("onboarding_step")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")

        val lockKeys = LockKeys(enabled = APP_LOCK_ENABLED, blockScreenshots = BLOCK_SCREENSHOTS)
    }

    /** Debug builds only. Absent means off: these never take the [AppLockSettings] defaults. */
    internal object DebugKeys {
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled_debug")
        val BLOCK_SCREENSHOTS = booleanPreferencesKey("block_screenshots_debug")

        val lockKeys = LockKeys(enabled = APP_LOCK_ENABLED, blockScreenshots = BLOCK_SCREENSHOTS, absentMeansOff = true)
    }

    internal class LockKeys(
        val enabled: Preferences.Key<Boolean>,
        val blockScreenshots: Preferences.Key<Boolean>,
        val absentMeansOff: Boolean = false,
    )
}

/** Unknown stored values (from a newer or older build) fall back to the defaults. */
private fun Preferences.toAppPreferences(lockKeys: DataStoreAppPreferencesRepository.LockKeys): AppPreferences {
    val defaults = AppPreferences()
    val keys = DataStoreAppPreferencesRepository.Keys
    return AppPreferences(
        theme = ThemePreference.entries.byKey(this[keys.THEME]) { it.storageKey } ?: defaults.theme,
        appLock = AppLockSettings(
            enabled = this[lockKeys.enabled] ?: (!lockKeys.absentMeansOff && defaults.appLock.enabled),
            timeout = LockTimeout.entries.byKey(this[keys.LOCK_TIMEOUT]) { it.storageKey }
                ?: defaults.appLock.timeout,
            blockScreenshots = this[lockKeys.blockScreenshots]
                ?: (!lockKeys.absentMeansOff && defaults.appLock.blockScreenshots),
        ),
        privacyMode = this[keys.PRIVACY_MODE] ?: defaults.privacyMode,
        numberingStyle = NumberingStyle.entries.byKey(this[keys.NUMBERING_STYLE]) { it.storageKey },
        regionPacks = this[keys.REGION_PACKS],
        homeCurrency = this[keys.HOME_CURRENCY]?.let(Currency::forCode),
        dailyRates = this[keys.DAILY_RATES] ?: defaults.dailyRates,
        readAnswersAloud = this[keys.READ_ANSWERS_ALOUD] ?: defaults.readAnswersAloud,
        onboarding = OnboardingProgress(
            currentStep = OnboardingStep.entries.byKey(this[keys.ONBOARDING_STEP]) { it.storageKey }
                ?: defaults.onboarding.currentStep,
            completed = this[keys.ONBOARDING_COMPLETED] ?: defaults.onboarding.completed,
        ),
    )
}

/**
 * `NumberingStyle` lives in `:core:common`, which knows nothing about storage, so its on-disk keys
 * are defined here. Like the other enums, they never change when a constant is renamed.
 */
internal val NumberingStyle.storageKey: String
    get() = when (this) {
        NumberingStyle.Indian -> "indian"
        NumberingStyle.International -> "international"
    }

private inline fun <T> List<T>.byKey(key: String?, storageKey: (T) -> String): T? =
    key?.let { k -> firstOrNull { storageKey(it) == k } }

/**
 * One DataStore per file per process, so this is only called from the Koin `single`. A corrupt file
 * is replaced with defaults rather than failing every read.
 */
internal fun createAppPreferencesDataStore(
    scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    produceFile: () -> File,
): DataStore<Preferences> = PreferenceDataStoreFactory.create(
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    scope = scope,
    produceFile = produceFile,
)

internal const val APP_PREFERENCES_FILE = "app_preferences"
