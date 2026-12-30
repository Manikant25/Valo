package com.manikant.valo.feature.activity.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.pipeline.PipelineRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * A-01's list, read from the same ledger Home and chat read, so a rebuild (a correction, a new
 * message) shows here as soon as it is published.
 */
internal class ActivityViewModel(pipeline: PipelineRepository) : ViewModel() {

    val state: StateFlow<ActivityUiState> = pipeline.state
        .map { it.ledger to it.restored }
        .distinctUntilChanged()
        .map { (ledger, restored) -> ActivityUiState(ledger.activityDays(), restored) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ActivityUiState())

    private companion object {
        /** Survives a configuration change without restarting the upstream flow. */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
