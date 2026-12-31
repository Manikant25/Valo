package com.manikant.valo.feature.debug.impl.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.core.data.llm.ModelWorkState
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.data.pipeline.ModelQueue
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.feature.debug.impl.ui.WHILE_SUBSCRIBED
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
    val model: ModelUiState = ModelUiState(),
)

/** The on-device model: lite mode or not, its background work, and what the pipeline made of the messages. */
internal data class ModelUiState(
    val status: ModelStatus = ModelStatus.Unloaded,
    val work: ModelWorkState = ModelWorkState.Idle,
    val queue: ModelQueue = ModelQueue(),
    /** Messages the pipeline accepted, by who read them (the first trace of each message). */
    val acceptedBy: Map<ParsedBy, Int> = emptyMap(),
    val inReview: Int = 0,
    val dropped: Int = 0,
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
    val onSpotCheck: () -> Unit = {},
    val onQuickAdd: () -> Unit = {},
    val onRunModel: () -> Unit = {},
    val onCancelModel: () -> Unit = {},
    val onRetryModel: () -> Unit = {},
)

internal class HubViewModel(
    private val repository: PipelineRepository,
    /** The counts read every message: worked out here, never on the main thread (QA-15, #249). */
    workDispatcher: CoroutineDispatcher,
) : ViewModel() {

    val uiState: StateFlow<HubUiState> =
        combine(repository.state, repository.modelStatus, repository.modelWork) { state, status, work ->
            state.toHub(status, work)
        }.flowOn(workDispatcher).stateIn(
            viewModelScope,
            WHILE_SUBSCRIBED,
            repository.state.value.toHub(repository.modelStatus.value, ModelWorkState.Idle),
        )

    /** Runs the model over the waiting messages now (battery not low). */
    fun runModel() = repository.startModelWork()

    fun cancelModel() = repository.cancelModelWork()

    /** Tries to load the model again after it failed, then runs it. */
    fun retryModel() {
        viewModelScope.launch {
            repository.retryModel()
            repository.startModelWork()
        }
    }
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

private fun PipelineState.toHub(status: ModelStatus, work: ModelWorkState): HubUiState {
    val firstTraces = messages.distinctBy { it.message.id }
    return HubUiState(
        dataset = dataset(),
        messages = messages.size,
        reviewItems = reviewQueue.size,
        instruments = ledger.instruments.size,
        transactions = ledger.transactions.size,
        activity = activity,
        model = ModelUiState(
            status = status,
            work = work,
            queue = modelQueue,
            acceptedBy = firstTraces
                .filter { it.outcome == MessageOutcome.ACCEPTED }
                .mapNotNull { it.extraction?.parsedBy }
                .groupingBy { it }
                .eachCount(),
            inReview = firstTraces.count { it.outcome == MessageOutcome.NEEDS_REVIEW },
            dropped = firstTraces.count { it.outcome == MessageOutcome.DROPPED },
        ),
    )
}
