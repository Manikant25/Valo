package com.manikant.valo.core.designsystem.util

import android.content.Context
import android.net.Uri
import android.provider.Settings

/** True when the user has turned system animations off (animator duration scale = 0). */
fun Context.isReduceMotionEnabled(): Boolean =
    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/** Content URI of the animator duration scale setting, for observing changes. */
val ANIMATOR_DURATION_SCALE_URI: Uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
