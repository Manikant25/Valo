package com.manikant.valo.core.security

import android.app.KeyguardManager
import android.content.Context

/**
 * Whether the phone is locked right now: its lock screen is up and the user's apps can't be reached
 * without unlocking. Keys made with `setUnlockedDeviceRequired(true)` can't decrypt then.
 */
fun interface DeviceLockState {
    fun isDeviceLocked(): Boolean
}

/** [DeviceLockState] from [KeyguardManager.isDeviceLocked], the same definition the Keystore uses. */
class KeyguardDeviceLockState(private val context: Context) : DeviceLockState {
    override fun isDeviceLocked(): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked ?: false
}
