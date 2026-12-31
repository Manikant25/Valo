package com.manikant.valo.feature.debug.impl.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.feature.debug.impl.ui.WHILE_SUBSCRIBED
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

internal data class InstrumentRow(
    val instrument: Instrument,
    val fundedBy: String?,
    val transactions: Int,
    val balance: Money?,
    val anchored: Boolean,
)

internal data class AccountsUiState(val rows: List<InstrumentRow> = emptyList())

/** The instruments the registry found, with what each holds. */
internal class AccountsViewModel(repository: PipelineRepository, workDispatcher: CoroutineDispatcher) : ViewModel() {

    val uiState: StateFlow<AccountsUiState> = repository.state.map { it.accounts() }.flowOn(workDispatcher)
        .stateIn(viewModelScope, WHILE_SUBSCRIBED, repository.state.value.accounts())
}

private fun PipelineState.accounts() = AccountsUiState(
    ledger.instruments.map { instrument ->
        val account = AccountLedger.of(ledger, instrument.id)
        InstrumentRow(
            instrument = instrument,
            fundedBy = instrument.fundedBy?.let { ledger.instrument(it)?.label ?: it },
            transactions = account.lines.size,
            balance = account.balance,
            anchored = account.anchored,
        )
    },
)

internal data class AccountLedgerUiState(
    val instrument: Instrument? = null,
    /** Newest first. */
    val lines: List<LedgerLine> = emptyList(),
    val anchored: Boolean = false,
) {
    val printedMismatches: Int get() = lines.count { it.printedMatches == false }
}

/** One instrument's own ledger with a running balance. */
internal class AccountLedgerViewModel(private val instrumentId: String, repository: PipelineRepository) : ViewModel() {

    val uiState: StateFlow<AccountLedgerUiState> = repository.state.map { it.account(instrumentId) }
        .stateIn(viewModelScope, WHILE_SUBSCRIBED, repository.state.value.account(instrumentId))
}

internal fun PipelineState.account(instrumentId: String): AccountLedgerUiState {
    val account = AccountLedger.of(ledger, instrumentId)
    return AccountLedgerUiState(ledger.instrument(instrumentId), account.lines.asReversed(), account.anchored)
}
