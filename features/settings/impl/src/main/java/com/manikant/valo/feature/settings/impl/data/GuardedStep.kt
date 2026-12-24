package com.manikant.valo.feature.settings.impl.data

import com.manikant.valo.core.designsystem.haptics.NoOpValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.haptics.ValoHaptics
import com.manikant.valo.feature.lock.api.ReauthGuard
import com.manikant.valo.feature.lock.api.ReauthResult
import com.manikant.valo.feature.lock.api.ReauthStep
import com.manikant.valo.feature.lock.api.Reauthenticator

/**
 * Runs [step] once the user has proved it's them (T-10): the system prompt headed [title] when the
 * phone has a screen lock, straight away when it hasn't (the screen's own typed confirmation
 * stands in). Cancelling does nothing; another failure goes to [onExplain] in the system's words.
 * [haptics] confirms a passed prompt and rejects a failed one (the button already confirmed the tap).
 */
internal fun Reauthenticator.guard(
    title: String,
    onExplain: (String) -> Unit,
    haptics: ValoHaptics = NoOpValoHaptics,
    step: () -> Unit,
) {
    fun follow(next: ReauthStep) = when (next) {
        ReauthStep.Proceed -> step()

        ReauthStep.Ask -> authenticate(title) { result ->
            when (val after = ReauthGuard.onResult(result)) {
                ReauthStep.Proceed -> {
                    if (result == ReauthResult.Confirmed) haptics.perform(ValoHapticEvent.Confirm)
                    step()
                }

                is ReauthStep.Explain -> {
                    haptics.perform(ValoHapticEvent.Reject)
                    onExplain(after.message)
                }

                // A prompt's end never asks again.
                ReauthStep.Ask, ReauthStep.Stay -> Unit
            }
        }

        is ReauthStep.Explain -> onExplain(next.message)

        ReauthStep.Stay -> Unit
    }
    follow(ReauthGuard.onConfirmed(hasScreenLock()))
}

/** For previews and tests: a phone without a screen lock, so nothing is asked. */
internal object NoScreenLockReauthenticator : Reauthenticator {
    override fun hasScreenLock(): Boolean = false

    override fun authenticate(title: String, onResult: (ReauthResult) -> Unit) = onResult(ReauthResult.NoScreenLock)
}
