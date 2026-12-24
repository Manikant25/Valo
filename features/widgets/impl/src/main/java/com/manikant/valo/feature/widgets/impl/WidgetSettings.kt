package com.manikant.valo.feature.widgets.impl

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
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
 * When the widget (W-01) shows "₹ ••••" instead of safe-to-spend. Privacy mode (T-04) hides it
 * whatever is chosen here, and app lock (L-01) goes further: while it is on the widget shows no
 * money at all, only "Open Valo". With both off, the default stays [WhenLocked], as APP_SPEC §8.8
 * says (hidden by default when the device is locked). Each value has an explicit [storageKey], so
 * renaming a constant never resets the user's choice.
 */
enum class HideAmounts(internal val storageKey: String) {
    /** Hidden on the lock screen, shown on the home screen, which only shows once the phone is unlocked. */
    WhenLocked("when_locked"),

    /** Hidden everywhere. */
    Always("always"),

    /** Shown everywhere, the lock screen included. */
    Never("never"),
}

/** The widget's own options, kept apart from the app's preferences. */
interface WidgetSettingsRepository {
    /** [HideAmounts.WhenLocked] until the user picks another. */
    val hideAmounts: Flow<HideAmounts>

    suspend fun setHideAmounts(value: HideAmounts)
}

internal class DataStoreWidgetSettingsRepository(private val dataStore: DataStore<Preferences>) :
    WidgetSettingsRepository {

    override val hideAmounts: Flow<HideAmounts> = dataStore.data
        // A read error falls back to the default, which hides amounts on the lock screen.
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            HideAmounts.entries.firstOrNull { it.storageKey == prefs[HIDE_AMOUNTS] }
                ?: HideAmounts.WhenLocked
        }
        .distinctUntilChanged()

    override suspend fun setHideAmounts(value: HideAmounts) {
        dataStore.edit { it[HIDE_AMOUNTS] = value.storageKey }
    }

    private companion object {
        /** The on-disk key: never rename it without a migration. */
        val HIDE_AMOUNTS = stringPreferencesKey("hide_amounts")
    }
}

internal fun createWidgetSettingsDataStore(
    scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    produceFile: () -> File,
): DataStore<Preferences> = PreferenceDataStoreFactory.create(
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    scope = scope,
    produceFile = produceFile,
)

internal const val WIDGET_SETTINGS_FILE = "widget_settings"
