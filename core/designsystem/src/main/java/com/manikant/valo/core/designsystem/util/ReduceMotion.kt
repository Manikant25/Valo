package com.manikant.valo.core.designsystem.util

import android.content.Context
import android.provider.Settings

/** True when the user has turned system animations off (animator duration scale = 0). */
fun Context.isReduceMotionEnabled(): Boolean =
    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
