package com.manikant.valo.feature.settings.impl.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.portability.DeleteEverything
import com.manikant.valo.core.data.portability.WipeOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The word typed to arm the button. English only for now, like the rest of the UI. */
internal const val DELETE_CONFIRM_WORD = "DELETE"

internal sealed interface DeleteState {
    data object Idle : DeleteState

    data object Deleting : DeleteState

    /** Valo deleted its files itself: the screen restarts the app into first launch. */
    data object RestartNeeded : DeleteState
}

internal class DeleteEverythingViewModel(private val wipe: DeleteEverything) : ViewModel() {

    private val mutableState = MutableStateFlow<DeleteState>(DeleteState.Idle)
    val state: StateFlow<DeleteState> = mutableState.asStateFlow()

    /** Runs only with the word typed exactly and the second confirmation given (the screen's dialog). */
    fun deleteEverything(typed: String) {
        if (typed.trim() != DELETE_CONFIRM_WORD || mutableState.value != DeleteState.Idle) return
        mutableState.value = DeleteState.Deleting
        viewModelScope.launch {
            // On SYSTEM_CLEARING Android ends the process; the screen stays on "Deleting" until then.
            if (wipe.deleteEverything() == WipeOutcome.DELETED_BY_APP) mutableState.value = DeleteState.RestartNeeded
        }
    }
}
