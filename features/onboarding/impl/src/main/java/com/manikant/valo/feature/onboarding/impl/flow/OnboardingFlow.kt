package com.manikant.valo.feature.onboarding.impl.flow

import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.datastore.OnboardingStep.AboutYou
import com.manikant.valo.core.datastore.OnboardingStep.AppLock
import com.manikant.valo.core.datastore.OnboardingStep.ConfirmAccounts
import com.manikant.valo.core.datastore.OnboardingStep.ConfirmFacts
import com.manikant.valo.core.datastore.OnboardingStep.DataSources
import com.manikant.valo.core.datastore.OnboardingStep.Done
import com.manikant.valo.core.datastore.OnboardingStep.FirstGoal
import com.manikant.valo.core.datastore.OnboardingStep.Import
import com.manikant.valo.core.datastore.OnboardingStep.Language
import com.manikant.valo.core.datastore.OnboardingStep.ModelSetup
import com.manikant.valo.core.datastore.OnboardingStep.Notifications
import com.manikant.valo.core.datastore.OnboardingStep.Permissions
import com.manikant.valo.core.datastore.OnboardingStep.PrivacyPromise
import com.manikant.valo.core.datastore.OnboardingStep.Transfer
import com.manikant.valo.core.datastore.OnboardingStep.Welcome

/** Which way through onboarding the user is going, chosen on Welcome (O-02). */
internal enum class OnboardingPath {
    /** A new user: every screen, O-01 to O-14. */
    Fresh,

    /** "Moving from another phone?": the data comes from the old phone, so only what can't move is asked. */
    MovingPhones,
}

/**
 * The order of onboarding's screens and its rules (APP_SPEC §4), with no Android in it:
 * - **Fresh:** O-01 to O-14 in order.
 * - **Moving phones:** Language, Welcome, the privacy promise, app lock, the transfer (D-01 or a
 *   backup restore, D-03), permissions (they don't move between phones), You're set. The spec's
 *   path leaves out the privacy promise; it is kept here because agreeing to the terms belongs to
 *   each install.
 * - **Permissions** is passed over when no chosen source needs access (none chosen, or all granted).
 * - **Skipping:** app lock may be skipped (O-04), and so may everything after O-09; from there
 *   "Skip the rest" goes straight to You're set.
 */
internal object OnboardingFlow {

    private val FRESH = listOf(
        Language,
        Welcome,
        PrivacyPromise,
        AppLock,
        ModelSetup,
        DataSources,
        Permissions,
        Import,
        ConfirmAccounts,
        ConfirmFacts,
        AboutYou,
        FirstGoal,
        Notifications,
        Done,
    )

    private val MOVING = listOf(Language, Welcome, PrivacyPromise, AppLock, Transfer, Permissions, Done)

    /** Steps after O-09, which may each be skipped. */
    private val OPTIONAL = setOf(ConfirmFacts, AboutYou, FirstGoal, Notifications)

    fun steps(path: OnboardingPath): List<OnboardingStep> = when (path) {
        OnboardingPath.Fresh -> FRESH
        OnboardingPath.MovingPhones -> MOVING
    }

    /** The screen after [step], or `null` after the last one. */
    fun next(step: OnboardingStep, path: OnboardingPath, needsPermissions: Boolean): OnboardingStep? =
        steps(path).dropWhile { it != step }.drop(1).firstOrNull { shows(it, needsPermissions) }

    /** The screen Back returns to, or `null` on the first one (Back then leaves the app). */
    fun previous(step: OnboardingStep, path: OnboardingPath, needsPermissions: Boolean): OnboardingStep? =
        steps(path).takeWhile { it != step }.lastOrNull { shows(it, needsPermissions) }
            ?.takeIf { step in steps(path) }

    /** Whether [step] has a "Skip" that moves on without an answer. */
    fun canSkip(step: OnboardingStep, path: OnboardingPath): Boolean =
        step == AppLock || (path == OnboardingPath.Fresh && step in OPTIONAL)

    /** Whether "Skip the rest" (straight to You're set) is offered on [step]: everything after O-09. */
    fun canSkipRest(step: OnboardingStep, path: OnboardingPath): Boolean =
        path == OnboardingPath.Fresh && step in OPTIONAL

    /**
     * Where a restart resumes: the saved [step] when it belongs to [path], else the start. After a
     * backup was [restored] on the transfer screen (the restore restarts the app), the screen after
     * the transfer: permissions, which don't move between phones, then You're set.
     */
    fun resumeAt(
        step: OnboardingStep,
        path: OnboardingPath,
        restored: Boolean = false,
        needsPermissions: Boolean = true,
    ): OnboardingStep = when {
        restored && path == OnboardingPath.MovingPhones && step == Transfer ->
            next(Transfer, path, needsPermissions) ?: Done

        else -> step.takeIf { it in steps(path) } ?: steps(path).first()
    }

    /** 1-based position of [step] and the path's length, for the progress indicator. */
    fun position(step: OnboardingStep, path: OnboardingPath): Pair<Int, Int> {
        val steps = steps(path)
        return (steps.indexOf(step) + 1).coerceAtLeast(1) to steps.size
    }

    private fun shows(step: OnboardingStep, needsPermissions: Boolean): Boolean =
        step != Permissions || needsPermissions
}
