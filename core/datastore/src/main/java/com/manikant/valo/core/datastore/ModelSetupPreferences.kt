package com.manikant.valo.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * What the user chose for Valo's brain (the on-device model) in onboarding's "Meet Valo's brain"
 * (O-05). Onboarding only records the choice; the model downloader reads it and acts on it
 * (download now, wait for Wi-Fi, or stay in Valo Lite).
 */
interface ModelSetupPreferences {

    /** The stored choice, `null` until the user made one, then every change. */
    val setup: Flow<ModelSetup?>

    suspend fun setSetup(setup: ModelSetup)
}

/** The O-05 choice, with whether the download may use mobile data. */
data class ModelSetup(val choice: ModelSetupChoice, val wifiOnly: Boolean = true)

enum class ModelSetupChoice(internal val storageKey: String) {
    /** Download in the background now (on Wi-Fi only when [ModelSetup.wifiOnly]). */
    DownloadNow("now"),

    /** Not now: offer it again later, on Wi-Fi. */
    Later("later"),

    /** Stay in Valo Lite: the same money picture and alerts, with simpler answers. */
    UseLite("lite"),
}

internal class DataStoreModelSetupPreferences(private val dataStore: DataStore<Preferences>) : ModelSetupPreferences {

    override val setup: Flow<ModelSetup?> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            ModelSetupChoice.entries.firstOrNull { it.storageKey == prefs[CHOICE] }
                ?.let { ModelSetup(it, wifiOnly = prefs[WIFI_ONLY] ?: true) }
        }
        .distinctUntilChanged()

    override suspend fun setSetup(setup: ModelSetup) {
        dataStore.edit {
            it[CHOICE] = setup.choice.storageKey
            it[WIFI_ONLY] = setup.wifiOnly
        }
    }

    /** Key names are the on-disk format: never rename one without a migration. */
    private companion object {
        val CHOICE = stringPreferencesKey("model_setup_choice")
        val WIFI_ONLY = booleanPreferencesKey("model_setup_wifi_only")
    }
}

internal const val MODEL_SETUP_FILE = "model_setup"
