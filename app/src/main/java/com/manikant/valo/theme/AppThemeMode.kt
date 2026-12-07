package com.manikant.valo.theme

import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.datastore.theme
import com.manikant.valo.core.designsystem.theme.ThemeMode
import com.manikant.valo.startup.StartupTask
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The app-wide theme mode that `ValoTheme` collects.
 *
 * It starts reading preferences in [scope] as soon as it is created (when the splash asks for
 * [LoadThemeTask]), off the main thread. Until the first read it holds [ThemeMode.System], which
 * matches the system-drawn splash and window background. The splash waits for that read, so the
 * first frame the user sees is already in the stored theme. Lives for the whole process, so an
 * activity recreated later starts from the loaded value.
 */
class AppThemeMode(preferences: AppPreferencesRepository, scope: CoroutineScope) {
    private val mode = MutableStateFlow(ThemeMode.System)
    private val firstRead = CompletableDeferred<Unit>()

    val themeMode: StateFlow<ThemeMode> = mode.asStateFlow()

    init {
        scope.launch {
            preferences.theme.collect { stored ->
                // Set the value before signalling, so a waiting splash never clears on the default.
                mode.value = stored.toThemeMode()
                firstRead.complete(Unit)
            }
        }
    }

    /** Suspends until the stored theme has been read once. */
    suspend fun awaitStoredTheme() = firstRead.await()
}

/** Keeps the splash up until the stored theme is known, so Home never appears in the wrong colours. */
class LoadThemeTask(private val appThemeMode: AppThemeMode) : StartupTask {
    override suspend fun run() = appThemeMode.awaitStoredTheme()
}

internal fun ThemePreference.toThemeMode(): ThemeMode = when (this) {
    ThemePreference.System -> ThemeMode.System
    ThemePreference.Light -> ThemeMode.Light
    ThemePreference.Dark -> ThemeMode.Dark
}
