package com.manikant.valo.feature.lock.api

/**
 * Re-authentication (T-10, APP_SPEC §8.7): before a step that can't be undone, such as restoring a
 * backup over this phone's data or Delete everything, the user proves it's still them with the
 * same system prompt as app lock: fingerprint, face or the phone's screen lock, never a PIN of
 * Valo's own. A phone without a screen lock has nothing to ask for; the screen then relies on its
 * own typed confirmation. The lock feature makes one for Compose screens; `:app` hands it out.
 */
interface Reauthenticator {

    /** Whether the phone has a secure lock screen (PIN, pattern or password) to ask for. */
    fun hasScreenLock(): Boolean

    /** Shows the system prompt headed [title]; [onResult] gets how it ended, once. */
    fun authenticate(title: String, onResult: (ReauthResult) -> Unit)
}

/** How a re-authentication prompt ended. */
sealed interface ReauthResult {
    /** The user proved it's them. */
    data object Confirmed : ReauthResult

    /** The user closed the prompt. */
    data object Cancelled : ReauthResult

    /** The phone has no screen lock any more (removed since the screen checked). */
    data object NoScreenLock : ReauthResult

    /** Anything else, such as the system's lockout after too many attempts, in the system's words. */
    data class Failed(val message: String) : ReauthResult
}

/** What a guarded step does next. */
sealed interface ReauthStep {
    /** Go ahead with the step. */
    data object Proceed : ReauthStep

    /** Show the system prompt first. */
    data object Ask : ReauthStep

    /** Do nothing: the user changed their mind. */
    data object Stay : ReauthStep

    /** Do nothing and show [message]. */
    data class Explain(val message: String) : ReauthStep
}

/**
 * The decisions around a guarded step, kept out of Compose so they can be tested. The step's own
 * confirmation (typing DELETE, the restore summary) always comes first; this only adds the prompt.
 */
object ReauthGuard {

    /** When the user confirms the step: ask the system if there is a screen lock, else go ahead. */
    fun onConfirmed(hasScreenLock: Boolean): ReauthStep = if (hasScreenLock) ReauthStep.Ask else ReauthStep.Proceed

    /**
     * When the prompt ends. A screen lock removed in the meantime falls back to the typed
     * confirmation already given, like a phone that never had one; removing it needed the old
     * credential anyway.
     */
    fun onResult(result: ReauthResult): ReauthStep = when (result) {
        ReauthResult.Confirmed -> ReauthStep.Proceed
        ReauthResult.Cancelled -> ReauthStep.Stay
        ReauthResult.NoScreenLock -> ReauthStep.Proceed
        is ReauthResult.Failed -> ReauthStep.Explain(result.message)
    }
}
