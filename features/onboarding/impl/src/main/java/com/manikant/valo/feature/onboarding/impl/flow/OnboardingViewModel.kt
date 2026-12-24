package com.manikant.valo.feature.onboarding.impl.flow

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.OnboardingStep
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** Where onboarding is: the screen, which way through, and what its top bar offers. */
internal data class OnboardingUiState(
    val step: OnboardingStep,
    val path: OnboardingPath,
    val position: Int,
    val count: Int,
    val canGoBack: Boolean,
    val canSkip: Boolean,
    val canSkipRest: Boolean,
    /** A backup replaced this phone's data on the transfer screen; the app has restarted since. */
    val restoredFromBackup: Boolean = false,
)

/** Something the screen does once. */
internal sealed interface OnboardingEvent {
    /** O-14 finished: open Home, where the tour starts. */
    data object Finished : OnboardingEvent
}

/**
 * Moves through onboarding (APP_SPEC §4) by [OnboardingFlow]'s rules and saves the step after
 * every move, so a killed app reopens at the same screen. Nothing shows ([state] is `null`) until
 * the saved progress is read.
 */
@Suppress("TooManyFunctions") // One function per thing the user can do on a step.
internal class OnboardingViewModel(
    private val preferences: AppPreferencesRepository,
    private val store: OnboardingStateStore,
    private val sources: SourceAccess,
) : ViewModel() {

    private val _state = MutableStateFlow<OnboardingUiState?>(null)
    val state: StateFlow<OnboardingUiState?> = _state.asStateFlow()

    private val _events = Channel<OnboardingEvent>(Channel.BUFFERED)
    val events: Flow<OnboardingEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            val stored = preferences.preferences.first().onboarding.currentStep
            val extras = store.extras.first()
            val resume = OnboardingFlow.resumeAt(
                step = stored,
                path = extras.path,
                restored = extras.restoredFromBackup,
                needsPermissions = needsPermissions(extras),
            )
            // Saved when it moved on from the step stored (after a restore), so the next start agrees.
            show(resume, extras.path, save = resume != stored)
        }
    }

    /** The main button: on to the next screen. */
    fun next() = move { current, extras -> OnboardingFlow.next(current.step, current.path, needsPermissions(extras)) }

    /** "Skip" on a skippable screen: on without an answer. */
    fun skip() {
        if (_state.value?.canSkip == true) next()
    }

    /** "Skip the rest", after O-09: straight to You're set. */
    fun skipRest() {
        val current = _state.value ?: return
        if (!current.canSkipRest) return
        viewModelScope.launch { show(OnboardingStep.Done, current.path) }
    }

    /** Back: the previous screen. Returns `false` on the first one, so Back leaves the app. */
    fun back(): Boolean {
        val canGoBack = _state.value?.canGoBack == true
        if (canGoBack) {
            move { state, extras ->
                OnboardingFlow.previous(state.step, state.path, needsPermissions(extras))
            }
        }
        return canGoBack
    }

    /** Welcome's "Get started". */
    fun startFresh() = choosePath(OnboardingPath.Fresh)

    /** Welcome's "Moving from another phone?". */
    fun startMovingPhones() = choosePath(OnboardingPath.MovingPhones)

    /** O-03's "I agree": the terms are accepted, then on to app lock. */
    fun acceptTerms() {
        viewModelScope.launch {
            store.update { it.copy(termsAccepted = true) }
            next()
        }
    }

    /**
     * "Set up fresh instead" on the transfer placeholder: the rest of the fresh path, from "Meet
     * Valo's brain" (language, terms and app lock are already done).
     */
    fun switchToFresh() {
        viewModelScope.launch {
            store.update { it.copy(path = OnboardingPath.Fresh) }
            show(OnboardingStep.ModelSetup, OnboardingPath.Fresh)
        }
    }

    /** O-14's "Show me my money": setup is done for good, and the tour waits on Home. */
    fun finish() {
        viewModelScope.launch {
            store.update { it.copy(tourPending = true) }
            preferences.completeOnboarding()
            _events.send(OnboardingEvent.Finished)
        }
    }

    private fun choosePath(path: OnboardingPath) {
        viewModelScope.launch {
            store.update { it.copy(path = path) }
            val extras = store.extras.first()
            OnboardingFlow.next(OnboardingStep.Welcome, path, needsPermissions(extras))?.let { show(it, path) }
        }
    }

    private fun move(target: (OnboardingUiState, OnboardingExtras) -> OnboardingStep?) {
        val current = _state.value ?: return
        viewModelScope.launch {
            val extras = store.extras.first()
            target(current, extras)?.let { show(it, current.path) }
        }
    }

    private suspend fun show(step: OnboardingStep, path: OnboardingPath, save: Boolean = true) {
        if (save) preferences.setOnboardingStep(step)
        val (position, count) = OnboardingFlow.position(step, path)
        _state.value = OnboardingUiState(
            step = step,
            path = path,
            position = position,
            count = count,
            canGoBack = OnboardingFlow.previous(step, path, needsPermissions = true) != null,
            canSkip = OnboardingFlow.canSkip(step, path),
            canSkipRest = OnboardingFlow.canSkipRest(step, path),
            restoredFromBackup = store.extras.first().restoredFromBackup,
        )
    }

    private fun needsPermissions(extras: OnboardingExtras): Boolean =
        sources.pending(sources.chosen(extras)).isNotEmpty()
}
