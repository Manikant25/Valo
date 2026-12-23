package com.manikant.valo.feature.onboarding.impl.steps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.datastore.ModelSetup
import com.manikant.valo.core.datastore.ModelSetupChoice
import com.manikant.valo.core.datastore.ModelSetupPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class BrainUiState(
    /** The phone has the memory for the full brain; otherwise Valo Lite is offered first. */
    val capable: Boolean = true,
    val wifiOnly: Boolean = true,
    val chosen: ModelSetupChoice? = null,
)

/**
 * O-05 Meet Valo's brain: records the download choice for the model downloader to act on
 * ([ModelSetupPreferences]). Nothing is downloaded here.
 */
internal class BrainViewModel(private val device: BrainDeviceCheck, private val setup: ModelSetupPreferences) :
    ViewModel() {

    private val _state = MutableStateFlow(BrainUiState())
    val state: StateFlow<BrainUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val stored = setup.setup.first()
            _state.value = BrainUiState(
                capable = device.hasRoomForBrain(),
                wifiOnly = stored?.wifiOnly ?: true,
                chosen = stored?.choice,
            )
        }
    }

    fun setWifiOnly(wifiOnly: Boolean) = _state.update { it.copy(wifiOnly = wifiOnly) }

    /** Saves [choice]; the caller moves on once it returns. */
    fun choose(choice: ModelSetupChoice, then: () -> Unit) {
        _state.update { it.copy(chosen = choice) }
        viewModelScope.launch {
            setup.setSetup(ModelSetup(choice, wifiOnly = _state.value.wifiOnly))
            then()
        }
    }
}
