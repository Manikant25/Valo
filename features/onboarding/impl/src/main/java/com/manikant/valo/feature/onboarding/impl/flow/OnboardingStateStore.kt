package com.manikant.valo.feature.onboarding.impl.flow

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.io.IOException

/** A place Valo can read money from, as chosen on "Where should Valo look?" (O-06). */
internal enum class DataSource(val storageKey: String) {
    Sms("sms"),
    Notifications("notifications"),
    Statements("statements"),
}

/**
 * Onboarding's own progress beyond the step (which lives in `AppPreferences.onboarding`), saved as
 * it changes so a killed app resumes where it was.
 */
internal data class OnboardingExtras(
    val path: OnboardingPath = OnboardingPath.Fresh,
    /** `null` until the user has seen O-06: the build's defaults apply. */
    val sources: Set<DataSource>? = null,
    /** The "About you" (O-11) question showing. */
    val aboutYouQuestion: Int = 0,
    val termsAccepted: Boolean = false,
    /** The 3-step tour over Home is still to show (set when O-14 finishes). */
    val tourPending: Boolean = false,
    /**
     * A backup file replaced this phone's data during *Moving from another phone?* (D-03). Kept in
     * this file, which a restore never touches (the archive doesn't carry onboarding progress), so
     * it survives the restore and the restart that follows it.
     */
    val restoredFromBackup: Boolean = false,
    /** O-13 has switched on the recommended alerts once (scam warnings); the user's changes stand after that. */
    val alertDefaultsApplied: Boolean = false,
)

internal interface OnboardingStateStore {
    val extras: Flow<OnboardingExtras>

    suspend fun update(change: (OnboardingExtras) -> OnboardingExtras)
}

internal class DataStoreOnboardingStateStore(private val dataStore: DataStore<Preferences>) : OnboardingStateStore {

    override val extras: Flow<OnboardingExtras> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it.toExtras() }
        .distinctUntilChanged()

    override suspend fun update(change: (OnboardingExtras) -> OnboardingExtras) {
        dataStore.edit { prefs ->
            val next = change(prefs.toExtras())
            prefs[PATH] = next.path.storageKey
            val sources = next.sources
            if (sources ==
                null
            ) {
                prefs.remove(SOURCES)
            } else {
                prefs[SOURCES] = sources.mapTo(sortedSetOf()) { it.storageKey }
            }
            prefs[ABOUT_YOU] = next.aboutYouQuestion
            prefs[TERMS] = next.termsAccepted
            prefs[TOUR] = next.tourPending
            prefs[RESTORED] = next.restoredFromBackup
            prefs[ALERT_DEFAULTS] = next.alertDefaultsApplied
        }
    }

    private fun Preferences.toExtras() = OnboardingExtras(
        path = OnboardingPath.entries.firstOrNull { it.storageKey == this[PATH] } ?: OnboardingPath.Fresh,
        sources = this[SOURCES]?.mapNotNullTo(linkedSetOf()) { key ->
            DataSource.entries.firstOrNull {
                it.storageKey ==
                    key
            }
        },
        aboutYouQuestion = this[ABOUT_YOU] ?: 0,
        termsAccepted = this[TERMS] ?: false,
        tourPending = this[TOUR] ?: false,
        restoredFromBackup = this[RESTORED] ?: false,
        alertDefaultsApplied = this[ALERT_DEFAULTS] ?: false,
    )

    /** Key names are the on-disk format: never rename one without a migration. */
    private companion object {
        val PATH = stringPreferencesKey("path")
        val SOURCES = stringSetPreferencesKey("sources")
        val ABOUT_YOU = intPreferencesKey("about_you_question")
        val TERMS = booleanPreferencesKey("terms_accepted")
        val TOUR = booleanPreferencesKey("tour_pending")
        val RESTORED = booleanPreferencesKey("restored_from_backup")
        val ALERT_DEFAULTS = booleanPreferencesKey("alert_defaults_applied")
    }
}

/** Kept by its own key, never by the constant name, which R8 may rename. */
internal val OnboardingPath.storageKey: String
    get() = when (this) {
        OnboardingPath.Fresh -> "fresh"
        OnboardingPath.MovingPhones -> "moving"
    }

/** An [OnboardingStateStore] that lasts as long as the process (tests, previews). */
internal class InMemoryOnboardingStateStore(initial: OnboardingExtras = OnboardingExtras()) : OnboardingStateStore {
    private val state = MutableStateFlow(initial)
    override val extras: Flow<OnboardingExtras> = state.asStateFlow()

    override suspend fun update(change: (OnboardingExtras) -> OnboardingExtras) = state.update(change)
}

internal const val ONBOARDING_STATE_FILE = "onboarding"
