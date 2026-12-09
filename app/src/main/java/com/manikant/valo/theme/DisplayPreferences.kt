package com.manikant.valo.theme

import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.designsystem.theme.ThemeMode
import com.manikant.valo.startup.StartupTask
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The stored settings that change how every screen is drawn: the theme mode that `ValoTheme`
 * collects, and privacy mode for `LocalPrivacyMode`.
 *
 * It starts reading preferences in [scope] as soon as it is created (when the splash asks for
 * [LoadDisplayPreferencesTask]), off the main thread. The splash waits for that first read, so the
 * first frame the user sees is already right. Lives for the whole process, so an activity
 * recreated later starts from the loaded values.
 */
class DisplayPreferences(preferences: AppPreferencesRepository, scope: CoroutineScope) {
    // Before the first read: the system theme, which matches the system-drawn splash and window.
    private val theme = MutableStateFlow(ThemeMode.System)

    // Before the first read: masked. If the read ever outlasts the splash cap, amounts stay hidden
    // for a moment rather than showing for a moment on a phone that has privacy mode on.
    private val privacy = MutableStateFlow(true)

    private val firstRead = CompletableDeferred<Unit>()

    val themeMode: StateFlow<ThemeMode> = theme.asStateFlow()
    val privacyMode: StateFlow<Boolean> = privacy.asStateFlow()

    init {
        scope.launch {
            preferences.preferences.collect { stored ->
                // Set the values before signalling, so a waiting splash never clears on the defaults.
                theme.value = stored.theme.toThemeMode()
                privacy.value = stored.privacyMode
                firstRead.complete(Unit)
            }
        }
    }

    /** Suspends until the stored preferences have been read once. */
    suspend fun awaitFirstRead() = firstRead.await()
}

/** Keeps the splash up until the stored theme and privacy mode are known. */
class LoadDisplayPreferencesTask(private val displayPreferences: DisplayPreferences) : StartupTask {
    override suspend fun run() = displayPreferences.awaitFirstRead()
}

internal fun ThemePreference.toThemeMode(): ThemeMode = when (this) {
    ThemePreference.System -> ThemeMode.System
    ThemePreference.Light -> ThemeMode.Light
    ThemePreference.Dark -> ThemeMode.Dark
}
