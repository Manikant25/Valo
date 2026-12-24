package com.manikant.valo.feature.lock.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.manikant.valo.feature.lock.api.ReauthResult
import com.manikant.valo.feature.lock.api.Reauthenticator

/**
 * T-10's [Reauthenticator] for a Compose screen: app lock's own prompt (biometrics with the
 * screen lock as the fallback), so Settings asks the same way the lock screen does. `:app` hands
 * it to the screens that need it. If the activity is recreated while the prompt is up, the late
 * result has nobody to go to and is dropped, which is the same as cancelling.
 */
@Composable
fun rememberReauthenticator(): Reauthenticator {
    val pending = remember { PendingReauth() }
    val prompt = rememberLockPrompt { outcome -> pending.deliver(outcome.toReauthResult()) }
    return PromptReauthenticator(prompt, pending)
}

private class PromptReauthenticator(private val prompt: LockPrompt, private val pending: PendingReauth) :
    Reauthenticator {
    override fun hasScreenLock(): Boolean = prompt.hasScreenLock()

    override fun authenticate(title: String, onResult: (ReauthResult) -> Unit) {
        pending.callback = onResult
        prompt.show(title)
    }
}

/** The caller waiting for the prompt's end; each result goes to it once. */
internal class PendingReauth {
    var callback: ((ReauthResult) -> Unit)? = null

    fun deliver(result: ReauthResult) {
        val waiting = callback ?: return
        callback = null
        waiting(result)
    }
}

internal fun LockAuthOutcome.toReauthResult(): ReauthResult = when (this) {
    LockAuthOutcome.Success -> ReauthResult.Confirmed
    LockAuthOutcome.Dismissed -> ReauthResult.Cancelled
    LockAuthOutcome.NoScreenLock -> ReauthResult.NoScreenLock
    is LockAuthOutcome.Failed -> ReauthResult.Failed(message)
}
