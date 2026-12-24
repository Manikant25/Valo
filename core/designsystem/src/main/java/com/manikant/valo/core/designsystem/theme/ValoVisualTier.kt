package com.manikant.valo.core.designsystem.theme

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService

/**
 * How much visual richness this phone gets right now. Effects that cost GPU time or battery
 * (blur, live shadows, long loops) check it and fall back to a flat equivalent; the layout and
 * content never depend on it. Read through `ValoTheme.visualTier`.
 */
enum class ValoVisualTier {
    /** Android 13+, enough memory, no battery saver, animations on: every effect. */
    Full,

    /** Android 12–12L, 4 GB or less, a low-RAM phone or battery saver: cheaper effects. */
    Reduced,

    /** Android 11 or older, or animations turned off: flat and still. */
    Basic,
}

/** The facts [valoVisualTier] decides from. */
data class VisualTierInputs(
    val sdkInt: Int,
    val isLowRamDevice: Boolean,
    val totalMemoryBytes: Long,
    val powerSave: Boolean,
    val reduceMotion: Boolean,
)

/** Picks the tier: Basic before Reduced before Full, so the strongest limit wins. */
fun valoVisualTier(inputs: VisualTierInputs): ValoVisualTier = with(inputs) {
    when {
        reduceMotion || sdkInt <= Build.VERSION_CODES.R -> ValoVisualTier.Basic

        sdkInt <= Build.VERSION_CODES.S_V2 ||
            isLowRamDevice ||
            totalMemoryBytes in 1..REDUCED_MAX_MEMORY_BYTES ||
            powerSave -> ValoVisualTier.Reduced

        else -> ValoVisualTier.Full
    }
}

/**
 * "4 GB" phones report a little under 4 GiB of total memory, and 6 GB phones well over it, so
 * this line sorts marketing sizes correctly.
 */
internal const val REDUCED_MAX_MEMORY_BYTES: Long = 4L * 1024 * 1024 * 1024

/**
 * The tier for this phone, updated live when battery saver turns on or off. [reduceMotion] comes
 * from the theme, which already tracks the animator duration scale.
 */
@Composable
internal fun rememberValoVisualTier(reduceMotion: Boolean): ValoVisualTier {
    val context = LocalContext.current
    val memory = remember(context) { context.memoryFacts() }
    var powerSave by remember(context) { mutableStateOf(context.isPowerSaveMode()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                powerSave = context.isPowerSaveMode()
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // Re-read in case the mode changed between composition and registration.
        powerSave = context.isPowerSaveMode()
        onDispose { context.unregisterReceiver(receiver) }
    }
    return remember(memory, powerSave, reduceMotion) {
        valoVisualTier(
            VisualTierInputs(
                sdkInt = Build.VERSION.SDK_INT,
                isLowRamDevice = memory.first,
                totalMemoryBytes = memory.second,
                powerSave = powerSave,
                reduceMotion = reduceMotion,
            ),
        )
    }
}

/** Whether the phone is a low-RAM device, and its total memory in bytes (0 if unknown). */
private fun Context.memoryFacts(): Pair<Boolean, Long> {
    val activityManager = getSystemService<ActivityManager>() ?: return false to 0L
    val info = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo)
    return activityManager.isLowRamDevice to info.totalMem
}

private fun Context.isPowerSaveMode(): Boolean = getSystemService<PowerManager>()?.isPowerSaveMode == true

val LocalValoVisualTier = staticCompositionLocalOf { ValoVisualTier.Full }
