package com.manikant.valo.feature.onboarding.api

import kotlinx.coroutines.flow.StateFlow

/**
 * Whether first-run setup (O-01 to O-14) still has to run. `:app` waits for the first read on the
 * splash, then starts the NavHost at [OnboardingRoute] or at Home, so a finished user never sees
 * onboarding again and a new one never sees a frame of Home first.
 */
interface OnboardingStatus {

    /** [OnboardingState.Checking] until the stored progress has been read. */
    val state: StateFlow<OnboardingState>

    /** Suspends until the stored progress has been read once. */
    suspend fun awaitFirstRead()
}

enum class OnboardingState {
    Checking,

    /** Setup hasn't finished: open onboarding at its saved step. */
    Needed,

    /** Setup finished (or was skipped to the end). */
    Done,
}
