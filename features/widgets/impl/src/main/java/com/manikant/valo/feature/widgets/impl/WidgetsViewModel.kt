package com.manikant.valo.feature.widgets.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The widget's options: when to hide amounts. A change redraws every placed widget at once. */
internal class WidgetsViewModel(private val settings: WidgetSettingsRepository, private val updater: WidgetUpdater) :
    ViewModel() {

    /** `null` until the option is read, so the screen never shows a wrong selection. */
    val hideAmounts: StateFlow<HideAmounts?> = settings.hideAmounts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), initialValue = null)

    fun onHideAmountsSelected(value: HideAmounts) {
        viewModelScope.launch {
            settings.setHideAmounts(value)
            updater.redrawNow()
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
