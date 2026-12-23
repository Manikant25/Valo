package com.manikant.valo.feature.onboarding.impl.steps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.profile.UserProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/** O-10's facts; `null` until the ledger and profile are read. */
internal data class NoticedUiState(val facts: List<NoticedFact>? = null)

/**
 * O-10 Valo noticed (APP_SPEC §4, §6): the engines' payday and recurring payments, each confirmed
 * with one tap. An answer goes into the profile at once (a confirmed payday or commitment, or a
 * remembered "No") and the fact leaves the list.
 */
internal class NoticedViewModel(
    pipeline: PipelineRepository,
    private val profile: UserProfileRepository,
    private val clock: Clock,
) : ViewModel() {

    /** Answered this time, hidden at once while the profile write lands. */
    private val answered = MutableStateFlow<Set<String>>(emptySet())

    val state: StateFlow<NoticedUiState> = combine(pipeline.state, profile.profile, answered) {
            state,
            stored,
            answered,
        ->
        val ledger = state.ledger
        val today = clock.todayIn(ledger.snapshot.zone)
        val names = ledger.payeeNames() + ledger.instruments.associate { it.id to it.label }
        NoticedUiState(NoticedFacts.from(ledger.snapshot, today, names, stored).filter { it.id !in answered })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), NoticedUiState())

    fun answer(fact: NoticedFact, answer: FactAnswer) {
        answered.update { it + fact.id }
        viewModelScope.launch { profile.update { NoticedFacts.apply(it, fact, answer) } }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
