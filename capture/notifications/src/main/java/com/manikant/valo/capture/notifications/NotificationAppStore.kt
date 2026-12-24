package com.manikant.valo.capture.notifications

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.io.IOException

/**
 * The user's notification app choice, as package names only:
 * - [added]: apps outside the allow-list the user chose to have read
 * - [removed]: allow-listed apps the user turned off
 * - [seen]: apps that have posted a notification since access was granted, offered under
 *   *Add another app*. Never what they posted.
 */
data class NotificationAppChoice(
    val added: Set<String> = emptySet(),
    val removed: Set<String> = emptySet(),
    val seen: Set<String> = emptySet(),
) {
    companion object {
        /** Enough for every app a phone shows notifications from; the oldest are dropped first. */
        const val MAX_SEEN = 200
    }
}

/** Where [NotificationAppChoice] lives. */
interface NotificationAppStore {
    /** The stored choice, then every change. */
    val choice: Flow<NotificationAppChoice>

    suspend fun update(change: (NotificationAppChoice) -> NotificationAppChoice)
}

/**
 * [NotificationAppStore] in its own DataStore file. Not part of a backup: which apps are on a phone
 * belongs to that phone.
 */
internal class DataStoreNotificationAppStore(private val dataStore: DataStore<Preferences>) : NotificationAppStore {

    override val choice: Flow<NotificationAppChoice> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            NotificationAppChoice(
                added = prefs[ADDED].orEmpty(),
                removed = prefs[REMOVED].orEmpty(),
                seen = prefs[SEEN].orEmpty(),
            )
        }
        .distinctUntilChanged()

    override suspend fun update(change: (NotificationAppChoice) -> NotificationAppChoice) {
        dataStore.edit { prefs ->
            val next = change(
                NotificationAppChoice(prefs[ADDED].orEmpty(), prefs[REMOVED].orEmpty(), prefs[SEEN].orEmpty()),
            )
            prefs[ADDED] = next.added
            prefs[REMOVED] = next.removed
            prefs[SEEN] = next.seen.toList().takeLast(NotificationAppChoice.MAX_SEEN).toSet()
        }
    }

    /** Key names are the on-disk format: never rename one without a migration. */
    private companion object {
        val ADDED = stringSetPreferencesKey("added")
        val REMOVED = stringSetPreferencesKey("removed")
        val SEEN = stringSetPreferencesKey("seen")
    }
}

/** A [NotificationAppStore] that lasts as long as the process (tests, previews). */
class InMemoryNotificationAppStore(initial: NotificationAppChoice = NotificationAppChoice()) : NotificationAppStore {
    private val state = MutableStateFlow(initial)
    override val choice: Flow<NotificationAppChoice> = state.asStateFlow()

    override suspend fun update(change: (NotificationAppChoice) -> NotificationAppChoice) = state.update(change)
}

internal const val NOTIFICATION_APPS_FILE = "notification_apps"
