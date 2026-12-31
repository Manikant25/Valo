package com.manikant.valo.feature.settings.impl.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.portability.DeleteEverything
import com.manikant.valo.core.data.portability.WipeOutcome
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The word typed to arm the button. English only for now, like the rest of the UI. */
internal const val DELETE_CONFIRM_WORD = "DELETE"

internal sealed interface DeleteState {
    data object Idle : DeleteState

    data object Deleting : DeleteState

    /** Valo deleted its files itself: the screen restarts the app into first launch. */
    data object RestartNeeded : DeleteState
}

/**
 * Valo's brain on this phone, for the "Also delete Valo's brain" choice (#243 QA-63, decision D6):
 * [sizeBytes] is the file's own size; [deleteToo] is off until the user ticks it.
 */
internal data class ModelChoice(val sizeBytes: Long, val deleteToo: Boolean = false)

/**
 * T-10 Delete everything. [modelFile] is the downloaded model when it is in place (read off the main
 * thread, on [ioDispatcher]); with one, the user may keep it, which is the default.
 */
internal class DeleteEverythingViewModel(
    private val wipe: DeleteEverything,
    private val modelFile: () -> File? = { null },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
) : ViewModel() {

    private val mutableState = MutableStateFlow<DeleteState>(DeleteState.Idle)
    val state: StateFlow<DeleteState> = mutableState.asStateFlow()

    private var file: File? = null
    private val mutableModel = MutableStateFlow<ModelChoice?>(null)

    /** Null while there is no model on the phone: then there is nothing to choose. */
    val model: StateFlow<ModelChoice?> = mutableModel.asStateFlow()

    init {
        viewModelScope.launch {
            val found = withContext(ioDispatcher) { modelFile() }
            file = found
            mutableModel.value = found?.let { ModelChoice(sizeBytes = it.length()) }
        }
    }

    fun setDeleteModel(deleteToo: Boolean) {
        if (mutableState.value != DeleteState.Idle) return
        mutableModel.value = mutableModel.value?.copy(deleteToo = deleteToo)
    }

    /** Runs only with the word typed exactly and the second confirmation given (the screen's dialog). */
    fun deleteEverything(typed: String) {
        if (typed.trim() != DELETE_CONFIRM_WORD || mutableState.value != DeleteState.Idle) return
        mutableState.value = DeleteState.Deleting
        val keep = file?.takeIf { mutableModel.value?.deleteToo == false }
        viewModelScope.launch {
            // On SYSTEM_CLEARING Android ends the process; the screen stays on "Deleting" until then.
            val outcome = wipe.deleteEverything(keep = setOfNotNull(keep))
            if (outcome == WipeOutcome.DELETED_BY_APP) mutableState.value = DeleteState.RestartNeeded
        }
    }
}
