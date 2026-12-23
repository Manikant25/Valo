package com.manikant.valo.feature.settings.impl.data

import android.content.Context
import android.content.Intent

/**
 * Starts Valo again in a fresh process, as after a restore: the pipeline, caches and screens all
 * read the restored data from the start instead of holding the old data in memory.
 */
internal fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    val component = launch.component ?: return
    context.startActivity(Intent.makeRestartActivityTask(component))
    Runtime.getRuntime().exit(0)
}
