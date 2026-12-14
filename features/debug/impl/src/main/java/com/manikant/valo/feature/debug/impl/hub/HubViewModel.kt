package com.manikant.valo.feature.debug.impl.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.feature.debug.impl.ui.WHILE_SUBSCRIBED
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** What the data on the developer screens comes from. */
internal sealed interface Dataset {
    /** The stored ledger hasn't been read yet: not the same as empty. */
    data object Restoring : Dataset

    data object Empty : Dataset

    data class Persona(val name: String) : Dataset

    data object RealCapture : Dataset

    /** Read back from the database after a restart. */
    data object Restored : Dataset
}

internal data class HubUiState(
    val dataset: Dataset = Dataset.Empty,
    val messages: Int = 0,
    val reviewItems: Int = 0,
    val instruments: Int = 0,
    val transactions: Int = 0,
    val activity: Activity? = null,
)

/** Where each developer screen is opened from. */
internal class HubActions(
    val onBack: () -> Unit,
    val onSources: () -> Unit,
    val onMessages: () -> Unit,
    val onReview: () -> Unit,
    val onAccounts: () -> Unit,
    val onMonth: () -> Unit,
    val onImport: () -> Unit,
    val onPlayground: () -> Unit,
)

internal class HubViewModel(repository: PipelineRepository) : ViewModel() {

    val uiState: StateFlow<HubUiState> = repository.state.map { it.toHub() }
        .stateIn(viewModelScope, WHILE_SUBSCRIBED, repository.state.value.toHub())
}

internal fun PipelineState.dataset(): Dataset {
    val persona = fixture?.persona
    return when {
        activity?.kind == ActivityKind.RESTORING -> Dataset.Restoring
        persona != null -> Dataset.Persona(persona)
        restored -> Dataset.Restored
        messages.isEmpty() && ledger.transactions.isEmpty() -> Dataset.Empty
        else -> Dataset.RealCapture
    }
}

private fun PipelineState.toHub() = HubUiState(
    dataset = dataset(),
    messages = messages.size,
    reviewItems = reviewQueue.size,
    instruments = ledger.instruments.size,
    transactions = ledger.transactions.size,
    activity = activity,
)
