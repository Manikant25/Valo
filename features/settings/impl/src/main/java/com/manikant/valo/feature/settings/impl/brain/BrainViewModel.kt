package com.manikant.valo.feature.settings.impl.brain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.modelstore.CatalogModel
import com.manikant.valo.ai.modelstore.DeviceCheck
import com.manikant.valo.ai.modelstore.ModelSettings
import com.manikant.valo.ai.modelstore.ModelState
import com.manikant.valo.ai.modelstore.ModelStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What T-05 shows. [device] is null until the device check (a disk read) is done. */
internal data class BrainUiState(
    val model: CatalogModel,
    val state: ModelState,
    val settings: ModelSettings,
    val device: DeviceCheck?,
)

/** T-05 Valo's brain over [ModelStore]; disk work runs on [ioDispatcher]. */
internal class BrainViewModel(private val store: ModelStore, private val ioDispatcher: CoroutineDispatcher) :
    ViewModel() {

    private val device = MutableStateFlow<DeviceCheck?>(null)

    val uiState: StateFlow<BrainUiState> =
        combine(store.state, store.settings, device) { state, settings, device ->
            BrainUiState(store.model, state, settings, device)
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            BrainUiState(store.model, store.state.value, store.settings.value, null),
        )

    init {
        viewModelScope.launch(ioDispatcher) { device.value = store.deviceCheck() }
    }

    fun download() = store.download()

    fun cancel() = store.cancel()

    fun delete() {
        viewModelScope.launch(ioDispatcher) {
            store.delete()
            device.value = store.deviceCheck()
        }
    }

    fun setAllowMobileData(allow: Boolean) = store.setAllowMobileData(allow)

    fun setUseLite(useLite: Boolean) = store.setUseLite(useLite)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
