package com.manikant.valo.feature.onboarding.impl.flow

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.feature.onboarding.api.TourTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The 3 tour hints after O-14, in order (APP_SPEC O-14), each pinned to its [target]. */
internal enum class TourStep(val target: TourTarget) {
    SafeToSpend(TourTarget.SafeToSpend),
    Owed(TourTarget.Owed),
    AskValo(TourTarget.AskValo),
}

/**
 * The tour over Home after "Show me my money": Safe-to-spend, then Owed, then Ask Valo. Shown once;
 * finishing or closing it clears the pending flag for good. `null` when there is no tour to show.
 */
internal class TourViewModel(private val store: OnboardingStateStore) : ViewModel() {

    private val index = MutableStateFlow(0)

    val step: StateFlow<TourStep?> = combine(store.extras, index) { extras, index ->
        if (extras.tourPending) TourStep.entries.getOrNull(index) else null
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    fun next() {
        if (index.value >= TourStep.entries.lastIndex) close() else index.update { it + 1 }
    }

    fun close() {
        viewModelScope.launch { store.update { it.copy(tourPending = false) } }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
