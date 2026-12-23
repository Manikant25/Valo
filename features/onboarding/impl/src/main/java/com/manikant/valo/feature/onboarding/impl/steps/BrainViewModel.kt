package com.manikant.valo.feature.onboarding.impl.steps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.modelstore.DeviceTier
import com.manikant.valo.ai.modelstore.ModelState
import com.manikant.valo.ai.modelstore.ModelStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** O-05's three answers. */
internal enum class BrainChoice {
    /** Download in the background now. */
    Download,

    /** Not now: nothing changes, Settings → Valo's brain offers it again. */
    Later,

    /** Valo Lite by choice. */
    UseLite,
}

internal data class BrainUiState(
    /** `null` until the device check (memory and free space) has run. */
    val tier: DeviceTier? = null,
    val wifiOnly: Boolean = true,
    /** The catalogue model's download size and licence. */
    val sizeBytes: Long = 0,
    val licence: String = "",
    val model: ModelState? = null,
) {
    /** The full brain is offered (with a warning on [DeviceTier.Warn]); otherwise Valo Lite leads. */
    val capable: Boolean get() = tier != DeviceTier.Unsupported
}

/**
 * O-05 Meet Valo's brain, over Valo's brain's store (#46): the device check picks the screen
 * (run on [ioDispatcher]: it reads the disk), "Download" starts the background download (mobile
 * data only if the user turned Wi-Fi only off), "Use Valo Lite" switches to lite mode, "Later"
 * changes nothing. The store's state shows a download already under way.
 */
internal class BrainViewModel(private val store: ModelStore, private val ioDispatcher: CoroutineDispatcher) :
    ViewModel() {

    private val choices = MutableStateFlow(BrainUiState(wifiOnly = !store.settings.value.allowMobileData))

    val state: StateFlow<BrainUiState> = combine(choices, store.state) { choices, model -> choices.copy(model = model) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, choices.value)

    init {
        viewModelScope.launch {
            val check = withContext(ioDispatcher) { store.deviceCheck() }
            choices.update {
                it.copy(
                    tier = check.tier,
                    sizeBytes = store.model.integrity.sizeBytes,
                    licence = store.model.licence.name,
                )
            }
        }
    }

    fun setWifiOnly(wifiOnly: Boolean) = choices.update { it.copy(wifiOnly = wifiOnly) }

    /** Acts on [choice], then [then] moves on. */
    fun choose(choice: BrainChoice, then: () -> Unit) {
        when (choice) {
            BrainChoice.Download -> {
                if (!choices.value.wifiOnly) store.setAllowMobileData(true)
                store.setUseLite(false)
                store.download()
            }

            BrainChoice.UseLite -> store.setUseLite(true)

            BrainChoice.Later -> Unit
        }
        then()
    }
}
