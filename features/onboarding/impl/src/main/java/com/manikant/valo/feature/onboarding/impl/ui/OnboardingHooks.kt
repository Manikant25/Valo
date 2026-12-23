package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.runtime.Composable

/** What onboarding needs from the rest of the app, wired by `:app`. */
class OnboardingHooks(
    /** O-14 finished: open Home (the tour starts there). */
    val onFinished: () -> Unit,
    /** O-09: the accounts list and editor, as a full screen that returns here. */
    val onOpenAccounts: () -> Unit,
    /** O-04: the lock feature's settings (app lock and hiding Valo in recent apps). */
    val appLockSetup: @Composable () -> Unit,
)
