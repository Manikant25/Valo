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
 * [appLockKey] is where the app lock's on/off is kept: [Keys.APP_LOCK_ENABLED], or
 * [DEBUG_APP_LOCK_KEY] in debug builds (see `dataStoreModule`).
 */
internal class DataStoreAppPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
    private val appLockKey: Preferences.Key<Boolean> = Keys.APP_LOCK_ENABLED,
) : AppPreferencesRepository {

    override val preferences: Flow<AppPreferences> = dataStore.data
        // A read error must not crash startup: fall back to defaults and let the user re-choose.
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it.toAppPreferences(appLockKey) }
        .distinctUntilChanged()

    override suspend fun setTheme(theme: ThemePreference) {
        dataStore.edit { it[Keys.THEME] = theme.storageKey }
    }

    override suspend fun setAppLockEnabled(enabled: Boolean) {
        dataStore.edit { it[appLockKey] = enabled }
    }

    override suspend fun setLockTimeout(timeout: LockTimeout) {
        dataStore.edit { it[Keys.LOCK_TIMEOUT] = timeout.storageKey }
    }

    override suspend fun setBlockScreenshots(enabled: Boolean) {
        dataStore.edit { it[Keys.BLOCK_SCREENSHOTS] = enabled }
    }

    override suspend fun setPrivacyMode(enabled: Boolean) {
        dataStore.edit { it[Keys.PRIVACY_MODE] = enabled }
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
        val ONBOARDING_STEP = stringPreferencesKey("onboarding_step")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    }
}

/** Unknown stored values (from a newer or older build) fall back to the defaults. */
private fun Preferences.toAppPreferences(appLockKey: Preferences.Key<Boolean>): AppPreferences {
    val defaults = AppPreferences()
    val keys = DataStoreAppPreferencesRepository.Keys
    return AppPreferences(
        theme = ThemePreference.entries.byKey(this[keys.THEME]) { it.storageKey } ?: defaults.theme,
        appLock = AppLockSettings(
            enabled = this[appLockKey] ?: defaults.appLock.enabled,
            timeout = LockTimeout.entries.byKey(this[keys.LOCK_TIMEOUT]) { it.storageKey }
                ?: defaults.appLock.timeout,
            blockScreenshots = this[keys.BLOCK_SCREENSHOTS] ?: defaults.appLock.blockScreenshots,
        ),
        privacyMode = this[keys.PRIVACY_MODE] ?: defaults.privacyMode,
        numberingStyle = NumberingStyle.entries.byKey(this[keys.NUMBERING_STYLE]) { it.storageKey },
        regionPacks = this[keys.REGION_PACKS],
        homeCurrency = this[keys.HOME_CURRENCY]?.let(Currency::forCode),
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

/** The app lock's on/off in debug builds; absent means off. An on-disk name: never rename it. */
internal val DEBUG_APP_LOCK_KEY = booleanPreferencesKey("app_lock_enabled_debug")
