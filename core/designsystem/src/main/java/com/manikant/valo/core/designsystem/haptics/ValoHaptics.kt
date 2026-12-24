package com.manikant.valo.core.designsystem.haptics

import android.annotation.SuppressLint
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.HapticFeedbackConstants.CLOCK_TICK
import android.view.HapticFeedbackConstants.CONFIRM
import android.view.HapticFeedbackConstants.CONTEXT_CLICK
import android.view.HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
import android.view.HapticFeedbackConstants.LONG_PRESS
import android.view.HapticFeedbackConstants.REJECT
import android.view.HapticFeedbackConstants.SEGMENT_TICK
import android.view.HapticFeedbackConstants.VIRTUAL_KEY
import android.view.View
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * What an interaction means, felt rather than seen. Screens name the meaning and [ValoHaptics]
 * picks the best feedback the phone has for it.
 */
enum class ValoHapticEvent {
    /** A step or a selection: a chip, a segment, a picker detent. */
    Tick,

    /** The screen's primary action, accepted. */
    Confirm,

    /** Something finished well: a goal reached, a backup saved. */
    Success,

    /** It didn't work: a wrong passphrase, a failed unlock. */
    Reject,

    /** Press and hold reveals a hidden amount. */
    Reveal,

    /** A drag crossed the point where letting go acts. */
    Threshold,
}

/** Plays [ValoHapticEvent]s. Read through `LocalValoHaptics.current`. */
fun interface ValoHaptics {
    fun perform(event: ValoHapticEvent)
}

/** For previews and tests: feels nothing. */
object NoOpValoHaptics : ValoHaptics {
    override fun perform(event: ValoHapticEvent) = Unit
}

/**
 * Haptics through [View.performHapticFeedback], which follows the system "Touch feedback"
 * setting. [enabled] is Valo's own switch on top of it, read on every event.
 */
class ViewValoHaptics(private val view: View, private val enabled: () -> Boolean = { true }) : ValoHaptics {
    override fun perform(event: ValoHapticEvent) {
        if (!enabled()) return
        view.performHapticFeedback(hapticFeedbackConstant(event, Build.VERSION.SDK_INT))
    }
}

/**
 * The [HapticFeedbackConstants] value for [event] on API level [sdkInt]. CONFIRM and REJECT
 * arrived in API 30, SEGMENT_TICK and GESTURE_THRESHOLD_ACTIVATE in API 34; older phones get the
 * closest older constant.
 */
@SuppressLint("InlinedApi") // Each newer constant is only returned on the API level that has it.
fun hapticFeedbackConstant(event: ValoHapticEvent, sdkInt: Int): Int {
    val api30 = sdkInt >= Build.VERSION_CODES.R
    val api34 = sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    return when (event) {
        ValoHapticEvent.Tick -> if (api34) SEGMENT_TICK else CLOCK_TICK
        ValoHapticEvent.Confirm, ValoHapticEvent.Success -> if (api30) CONFIRM else VIRTUAL_KEY
        ValoHapticEvent.Reject -> if (api30) REJECT else LONG_PRESS
        ValoHapticEvent.Reveal -> LONG_PRESS
        ValoHapticEvent.Threshold -> if (api34) GESTURE_THRESHOLD_ACTIVATE else CONTEXT_CLICK
    }
}

/** `ValoTheme` provides the view's haptics; previews and tests get [NoOpValoHaptics]. */
val LocalValoHaptics = staticCompositionLocalOf<ValoHaptics> { NoOpValoHaptics }
