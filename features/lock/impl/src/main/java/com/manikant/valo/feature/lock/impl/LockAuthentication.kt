package com.manikant.valo.feature.lock.impl

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricPrompt
import androidx.biometric.AuthenticationRequest
import androidx.biometric.AuthenticationRequest.Biometric
import androidx.biometric.AuthenticationResult
import androidx.biometric.AuthenticationResultLauncher
import androidx.biometric.compose.rememberAuthenticationLauncher
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

/**
 * Whether the phone has a screen lock (PIN, pattern or password). App lock needs one: biometrics
 * fall back to it, and without it there is nothing to ask for.
 */
internal fun Context.hasScreenLock(): Boolean = getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

/** How a `BiometricPrompt` ended, reduced to what the lock's screens act on. */
internal sealed interface LockAuthOutcome {
    data object Success : LockAuthOutcome

    /** The user closed the prompt: nothing to say. */
    data object Dismissed : LockAuthOutcome

    /** The phone has no screen lock any more. */
    data object NoScreenLock : LockAuthOutcome

    /** Anything else, such as the system's lockout after too many attempts, in the system's words. */
    data class Failed(val message: String) : LockAuthOutcome
}

internal fun AuthenticationResult.toOutcome(): LockAuthOutcome = when (this) {
    is AuthenticationResult.Success -> LockAuthOutcome.Success

    is AuthenticationResult.Error -> when (errorCode) {
        // androidx.biometric reports the platform's error codes. With the screen lock as the fallback
        // there is no negative button to press.
        BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
        BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
        -> LockAuthOutcome.Dismissed

        BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL -> LockAuthOutcome.NoScreenLock

        else -> LockAuthOutcome.Failed(errString.toString())
    }

    else -> LockAuthOutcome.Dismissed
}

/**
 * Asks for biometrics (class 2 or better) with the device's screen lock as the fallback, so it
 * works on every phone with a screen lock, with or without a fingerprint or face enrolled. Valo
 * never has a PIN of its own (APP_SPEC §3); after too many failed attempts the system's own
 * lockout applies.
 */
internal fun lockRequest(title: String, subtitle: String): AuthenticationRequest =
    AuthenticationRequest.biometricRequest(title, Biometric.Fallback.DeviceCredential) {
        setMinStrength(Biometric.Strength.Class2)
        setSubtitle(subtitle)
        setIsConfirmationRequired(false)
    }

/** A `BiometricPrompt` launcher for Compose; [onOutcome] gets each attempt's end. */
@Composable
internal fun rememberLockPrompt(onOutcome: (LockAuthOutcome) -> Unit): LockPrompt {
    val current by rememberUpdatedState(onOutcome)
    val launcher = rememberAuthenticationLauncher { result -> current(result.toOutcome()) }
    val subtitle = stringResource(R.string.lock_prompt_subtitle)
    val context = LocalContext.current
    return LockPrompt(launcher, subtitle, context)
}

/** Shows the prompt with a [title] of the caller's choosing. */
internal class LockPrompt(
    private val launcher: AuthenticationResultLauncher,
    private val subtitle: String,
    private val context: Context,
) {
    fun hasScreenLock(): Boolean = context.hasScreenLock()

    fun show(title: String) = launcher.launch(lockRequest(title, subtitle))
}
