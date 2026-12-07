package com.manikant.valo

import android.app.Application
import android.os.StrictMode

/**
 * Keep [onCreate] cheap: everything here runs before the first frame. Heavy work belongs in a
 * splash StartupTask (off the main thread, capped at 1.5 s) or behind lazy initialisation.
 */
class ValoApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) enableStrictMode()
    }

    /**
     * Debug builds log disk and network access on the main thread, plus leaked closeables and
     * activities, so startup regressions show up in Logcat (tag StrictMode) during development.
     */
    private fun enableStrictMode() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .detectCustomSlowCalls()
                .penaltyLog()
                .build(),
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedSqlLiteObjects()
                .detectActivityLeaks()
                .detectLeakedRegistrationObjects()
                .penaltyLog()
                .build(),
        )
    }
}
