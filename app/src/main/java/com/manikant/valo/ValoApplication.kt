package com.manikant.valo

import android.app.Application
import android.os.StrictMode
import android.util.Log
import androidx.work.Configuration
import com.manikant.valo.core.data.fx.startDailyRates
import com.manikant.valo.core.designsystem.theme.warmUpValoFonts
import com.manikant.valo.di.valoModules
import com.manikant.valo.feature.alerts.impl.startAlerts
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

/**
 * Keep [onCreate] cheap: everything here runs before the first frame. Heavy work belongs in a
 * splash StartupTask (off the main thread, capped at 1.5 s) or behind lazy initialisation.
 */
class ValoApplication :
    Application(),
    Configuration.Provider {

    /**
     * WorkManager (the model's background extraction) is initialised on first use instead of at
     * launch: its startup initializer is removed in the manifest.
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        // The model's `:llm` process (debug builds) runs only its service: no Koin graph, alerts
        // or fonts there, which would cost memory next to the model and start work twice.
        if (getProcessName() != packageName) return
        if (BuildConfig.DEBUG) enableStrictMode()
        warmUpFontsInBackground()
        startDependencyInjection()
    }

    /**
     * Koin only records the definitions here (well under a millisecond); every definition is
     * created on first use. Nothing that touches disk may be declared `createdAtStart`. The alert
     * checks start off the main thread.
     */
    private fun startDependencyInjection() {
        val koin = startKoin {
            androidContext(this@ValoApplication)
            modules(valoModules)
        }.koin
        // Scam warnings and pace alerts follow live messages for as long as the process runs.
        koin.startAlerts()
        // The daily exchange-rate download runs while its switch is on.
        koin.startDailyRates()
    }

    /**
     * Compose lays out the first frame behind the splash, right after MainActivity.onCreate, and
     * loading the four font files there costs tens of milliseconds on the main thread. Starting the
     * load here, on its own thread, gives it a head start of the whole activity launch, so the first
     * text layout finds the fonts already cached.
     */
    @Suppress("TooGenericExceptionCaught") // Any failure is logged and skipped, never a crash.
    private fun warmUpFontsInBackground() {
        Thread({
            // Only an optimisation: if it fails, Compose loads the fonts itself on first use.
            try {
                warmUpValoFonts(this)
            } catch (e: Exception) {
                Log.w(TAG, "Font warm-up skipped: ${e.javaClass.simpleName}")
            }
        }, "ValoFontWarmUp").start()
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

    private companion object {
        const val TAG = "ValoApplication"
    }
}
