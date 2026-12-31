package com.manikant.valo.feature.accounts.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the user set in the editor for one instrument. */
internal data class InstrumentEdit(
    val id: String,
    val label: String,
    val type: InstrumentType,
    val fundedBy: String?,
    val statementDay: Int?,
    val dueDay: Int?,
) {
    /** The label isn't blank and the days are days of a month. */
    val isValid: Boolean
        get() = label.isNotBlank() && label.trim().length <= MAX_LABEL &&
            listOfNotNull(statementDay, dueDay).all { it in DAYS }

    /** [current] as the user confirmed it; funding and days only where the type has them. */
    fun applyTo(current: Instrument): Instrument {
        val billed = type in AccountsUiState.BILLED
        return current.copy(
            label = label.trim(),
            type = type,
            fundedBy = fundedBy?.takeIf { type in AccountsUiState.FUNDED_BY },
            statementDay = statementDay.takeIf { billed },
            dueDay = dueDay.takeIf { billed },
            confirmedByUser = true,
        )
    }

    companion object {
        const val MAX_LABEL = 40
        val DAYS = 1..31

        fun of(instrument: Instrument) = InstrumentEdit(
            id = instrument.id,
            label = instrument.label,
            type = instrument.type,
            fundedBy = instrument.fundedBy,
            statementDay = instrument.statementDay,
            dueDay = instrument.dueDay,
        )
    }
}

/**
 * C-01's state and the confirm-and-label actions. Every decision goes to [PipelineRepository],
 * which stores it in the encrypted database and rebuilds the ledger with it, so the totals on
 * every screen follow; the list updates from the rebuilt ledger.
 */
internal class AccountsViewModel(
    private val pipeline: PipelineRepository,
    /** Where the list is worked out from each new ledger: never the main thread (QA-15, #249). */
    worker: CoroutineDispatcher,
) : ViewModel() {

    val state: StateFlow<AccountsUiState> = pipeline.state
        .map { it.toAccountsUiState() }
        .distinctUntilChanged()
        .flowOn(worker)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = pipeline.state.value.toAccountsUiState(),
        )

    /** Confirms the instrument as edited: label, type, funding, statement and due days. */
    fun confirm(edit: InstrumentEdit) {
        if (!edit.isValid) return
        val current = pipeline.state.value.ledger.instrument(edit.id) ?: return
        decide(InstrumentChoice(edit.applyTo(current)))
    }

    /** [id] is the same instrument as [into]: its transactions move there. */
    fun merge(id: String, into: String) {
        val ledger = pipeline.state.value.ledger
        val current = ledger.instrument(id)?.takeIf { id != into && ledger.instrument(into) != null } ?: return
        decide(InstrumentChoice(current, mergedInto = into))
    }

    /** [id] isn't the user's: its messages leave the ledger. */
    fun notMine(id: String) {
        val current = pipeline.state.value.ledger.instrument(id) ?: return
        decide(InstrumentChoice(current, notMine = true))
    }

    /** Takes back "not mine" or a merge: [id] is a discovered instrument of its own again. */
    fun restore(id: String) {
        viewModelScope.launch { pipeline.forgetInstrumentChoice(id) }
    }

    private fun decide(choice: InstrumentChoice) {
        viewModelScope.launch { pipeline.decideInstrument(choice) }
    }

    private companion object {
        /** Survives a configuration change without restarting the upstream flow. */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
