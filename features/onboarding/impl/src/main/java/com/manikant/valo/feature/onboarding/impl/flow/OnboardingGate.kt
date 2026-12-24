package com.manikant.valo.feature.onboarding.impl.flow

import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.feature.onboarding.api.OnboardingState
import com.manikant.valo.feature.onboarding.api.OnboardingStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * [OnboardingStatus] from the stored progress. One per process: it starts reading in [scope] when
 * created (when the splash asks for it) and follows every change, so finishing onboarding flips it.
 */
internal class OnboardingGate(preferences: AppPreferencesRepository, scope: CoroutineScope) : OnboardingStatus {

    private val _state = MutableStateFlow(OnboardingState.Checking)
    override val state: StateFlow<OnboardingState> = _state.asStateFlow()

    private val firstRead = CompletableDeferred<Unit>()

    init {
        scope.launch {
            preferences.preferences.map { it.onboarding.completed }.distinctUntilChanged().collect { completed ->
                _state.value = if (completed) OnboardingState.Done else OnboardingState.Needed
                firstRead.complete(Unit)
            }
        }
    }

    override suspend fun awaitFirstRead() = firstRead.await()
}
