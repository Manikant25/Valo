package com.manikant.valo.feature.debug.impl.month

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.MonthReport
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.data.pipeline.TotalCheck
import com.manikant.valo.core.data.pipeline.TotalKind
import com.manikant.valo.core.data.pipeline.monthReport
import com.manikant.valo.core.data.pipeline.months
import com.manikant.valo.feature.debug.impl.ui.WHILE_SUBSCRIBED
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.YearMonth

internal data class MonthUiState(
    val months: List<YearMonth> = emptyList(),
    val month: YearMonth? = null,
    val report: MonthReport? = null,
    /** Instrument id → label, for the Owed and coverage lines. */
    val instruments: Map<String, String> = emptyMap(),
    val persona: String? = null,
) {
    private val checks: Map<Pair<TotalKind, String?>, TotalCheck> =
        report?.checks.orEmpty().associateBy { it.kind to it.key }

    val hasPrevious: Boolean get() = month != null && months.indexOf(month) > 0
    val hasNext: Boolean get() = month != null && months.indexOf(month) < months.lastIndex
    val checked: Int get() = report?.checks?.size ?: 0
    val matching: Int get() = report?.checks?.count { it.matches } ?: 0

    /** The truth for one number, when a persona is loaded. */
    fun expected(kind: TotalKind, key: String? = null): Money? = checks[kind to key]?.expected

    /** Categories or Owed instruments the engines or the truth have, sorted. */
    fun keys(kind: TotalKind): List<String> = report?.checks.orEmpty().filter { it.kind == kind }.mapNotNull { it.key }
}

/**
 * The month view: the engines' Spent, Cash flow, Owed and coverage for one month, and for a
 * generator persona each number next to `totals.json`. Reports are computed on [workDispatcher].
 */
internal class MonthViewModel(repository: PipelineRepository, workDispatcher: CoroutineDispatcher) : ViewModel() {

    /** `null` until the user picks one: then the latest month with data. */
    private val picked = MutableStateFlow<YearMonth?>(null)

    val uiState: StateFlow<MonthUiState> = combine(repository.state, picked, ::report)
        .flowOn(workDispatcher)
        .stateIn(viewModelScope, WHILE_SUBSCRIBED, MonthUiState())

    fun previous() = step(-1)

    fun next() = step(1)

    private fun step(by: Int) {
        val state = uiState.value
        val index = state.months.indexOf(state.month ?: return) + by
        state.months.getOrNull(index)?.let { picked.value = it }
    }
}

private fun report(state: PipelineState, picked: YearMonth?): MonthUiState {
    val months = state.months()
    val month = picked?.takeIf { it in months } ?: months.lastOrNull()
    return MonthUiState(
        months = months,
        month = month,
        report = month?.let(state::monthReport),
        instruments = state.ledger.instruments.associate { it.id to it.label },
        persona = state.fixture?.persona,
    )
}
