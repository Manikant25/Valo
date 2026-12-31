package com.manikant.valo.feature.debug.impl.sources

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.CaptureSourceStatus
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.feature.debug.impl.ui.WHILE_SUBSCRIBED
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A count on the ledger's side next to the persona's truth. */
internal data class CountCheck(val ours: Int, val truth: Int) {
    val matches: Boolean get() = ours == truth
}

/** How a loaded persona's ledger compares with its `ledger.json` and `statements.json`. */
internal data class PersonaComparison(
    val persona: String,
    val messages: CountCheck,
    /** Against what a message or an imported statement reported: what the app could capture. */
    val transactions: CountCheck,
    /** Cash, UPI Lite and wallet spends nothing reported: in the truth only, never a mismatch (QA-69). */
    val unreported: Int,
    val instruments: CountCheck,
    val cycles: CountCheck,
    val statements: CountCheck,
    val linesMatched: Int,
    val linesAdded: Int,
)

/** What the user chose on this screen. */
internal data class SourceChoices(
    val withStatements: Boolean = true,
    val withCorrections: Boolean = true,
    /** Messages read by the last backfill. */
    val lastBackfill: Int? = null,
    val confirmingClear: Boolean = false,
)

internal data class SourcesUiState(
    val personas: List<String> = emptyList(),
    val choices: SourceChoices = SourceChoices(),
    val comparison: PersonaComparison? = null,
    val outcomes: Map<MessageOutcome, Int> = emptyMap(),
    val sources: List<CaptureSourceStatus> = emptyList(),
    val liveSkipped: Int = 0,
    val activity: Activity? = null,
) {
    val busy: Boolean get() = activity != null
    val notifications: CaptureSourceStatus? get() = sources.firstOrNull { it.sourceType == SourceType.NOTIFICATION }

    /** `null` in the Play build, which has no SMS source. */
    val sms: CaptureSourceStatus? get() = sources.firstOrNull { it.sourceType == SourceType.SMS }
}

/** Data sources: a generator persona, real capture on this phone, and deleting everything. */
internal class SourcesViewModel(
    private val repository: PipelineRepository,
    /**
     * The outcome counts and the persona comparison read every message, and a persona load
     * publishes progress every few dozen of them: worked out here, never on the main thread (QA-15).
     */
    workDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val choices = MutableStateFlow(SourceChoices())
    private val sources = MutableStateFlow(repository.captureSources())

    val uiState: StateFlow<SourcesUiState> = combine(repository.state, choices, sources) { state, choices, sources ->
        state.toUiState(repository.personas, choices, sources)
    }.flowOn(workDispatcher).stateIn(
        viewModelScope,
        WHILE_SUBSCRIBED,
        repository.state.value.toUiState(repository.personas, choices.value, sources.value),
    )

    fun setWithStatements(value: Boolean) = choices.update { it.copy(withStatements = value) }

    fun setWithCorrections(value: Boolean) = choices.update { it.copy(withCorrections = value) }

    fun loadPersona(persona: String) {
        val chosen = choices.value
        viewModelScope.launch { repository.loadPersona(persona, chosen.withStatements, chosen.withCorrections) }
    }

    /** Re-reads access after the user came back from a permission dialog or system settings. */
    fun refreshSources() {
        sources.value = repository.captureSources()
    }

    /** Reads the SMS inbox, newest first; [limit] `null` reads all of it. */
    fun backfill(limit: Int?) {
        viewModelScope.launch {
            val read = repository.backfill(SourceType.SMS, limit)
            choices.update { it.copy(lastBackfill = read) }
        }
    }

    fun askToClear() = choices.update { it.copy(confirmingClear = true) }

    fun cancelClear() = choices.update { it.copy(confirmingClear = false) }

    fun clearAll() {
        choices.update { it.copy(confirmingClear = false, lastBackfill = null) }
        viewModelScope.launch { repository.clearAll() }
    }
}

private fun PipelineState.toUiState(
    personas: List<String>,
    choices: SourceChoices,
    sources: List<CaptureSourceStatus>,
) = SourcesUiState(
    personas = personas,
    choices = choices,
    comparison = comparison(),
    outcomes = messages.groupingBy { it.outcome }.eachCount(),
    sources = sources,
    liveSkipped = liveSkipped,
    activity = activity,
)

private fun PipelineState.comparison(): PersonaComparison? {
    val truth = fixture ?: return null
    val withStatements = statements.isNotEmpty()
    return PersonaComparison(
        persona = truth.persona,
        messages = CountCheck(messages.size, truth.messageCount),
        transactions = CountCheck(ledger.transactions.size, truth.reportedTransactions(withStatements)),
        unreported = truth.unreportedTransactions(withStatements),
        instruments = CountCheck(ledger.instruments.size, truth.instruments.size),
        cycles = CountCheck(ledger.cycles.size, truth.cycleCount),
        statements = CountCheck(statements.size, truth.statementCount),
        linesMatched = statements.sumOf { it.matched },
        linesAdded = statements.sumOf { it.added },
    )
}
