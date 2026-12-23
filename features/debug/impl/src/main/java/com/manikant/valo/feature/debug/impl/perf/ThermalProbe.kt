package com.manikant.valo.feature.debug.impl.perf

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager

/** The phone's heat and power at one moment. */
internal data class ThermalSample(
    /** `PowerManager.THERMAL_STATUS_*`: 0 none, 1 light, 2 moderate, 3 severe, 4 critical and up. */
    val status: Int,
    /**
     * `PowerManager.getThermalHeadroom(0)`: 1.0 is where the system starts throttling (severe).
     * Null before Android 11, when the phone has no thermal HAL support, or when asked again within
     * a second (the system answers NaN then).
     */
    val headroom: Float?,
    /** Battery temperature in °C; null if the phone doesn't report it. */
    val batteryTempC: Double?,
    /** Charge in percent. */
    val batteryPercent: Int?,
    /** On a charger or USB: drain and heat readings are not off-cable numbers. */
    val plugged: Boolean,
)

internal fun interface ThermalProbe {
    fun sample(): ThermalSample
}

/** [ThermalProbe] on `PowerManager` and the sticky battery broadcast. */
internal class AndroidThermalProbe(private val context: Context) : ThermalProbe {

    private val power = context.getSystemService(PowerManager::class.java)

    override fun sample(): ThermalSample {
        // A null receiver only reads the sticky broadcast; nothing is registered.
        val battery: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val temp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, UNKNOWN)?.takeIf { it != UNKNOWN }
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, UNKNOWN)?.takeIf { it != UNKNOWN }
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, UNKNOWN)?.takeIf { it > 0 }
        val headroom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            power.getThermalHeadroom(0).takeUnless { it.isNaN() }
        } else {
            null
        }
        return ThermalSample(
            status = power.currentThermalStatus,
            headroom = headroom,
            batteryTempC = temp?.let { it / TENTHS },
            batteryPercent = if (level != null && scale != null) level * PERCENT / scale else null,
            plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
        )
    }

    private companion object {
        const val UNKNOWN = Int.MIN_VALUE
        const val TENTHS = 10.0
        const val PERCENT = 100
    }
}
