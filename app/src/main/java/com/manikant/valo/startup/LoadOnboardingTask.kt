package com.manikant.valo.startup

import com.manikant.valo.feature.onboarding.api.OnboardingStatus

/**
 * Keeps the splash up until onboarding's saved progress is read, so a first launch hands over to
 * onboarding (O-01) and a finished user to Home, never a frame of the wrong one.
 */
class LoadOnboardingTask(private val onboarding: OnboardingStatus) : StartupTask {
    override suspend fun run() = onboarding.awaitFirstRead()
}
