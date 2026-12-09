package com.manikant.valo.feature.home.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.datastore.theme
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Home's state. For now only the theme choice, so theme switching can be tried on a device before
 * Settings (T-01) exists; it moves there when Settings arrives.
 */
internal class HomeViewModel(private val preferences: AppPreferencesRepository) : ViewModel() {

    /** `null` until preferences are read, so the picker never shows a wrong selection. */
    val theme: StateFlow<ThemePreference?> = preferences.theme
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), initialValue = null)

    fun onThemeSelected(theme: ThemePreference) {
        viewModelScope.launch { preferences.setTheme(theme) }
    }

    private companion object {
        /** Survives a configuration change without restarting the upstream flow. */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
