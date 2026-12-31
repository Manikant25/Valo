package com.manikant.valo.feature.alerts.impl.reading

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.manikant.valo.core.data.llm.ModelWorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Pause on the background-reading notification (#292): stops the reading now, and it stays
 * paused until Valo is next opened (owner decision, 2026-12-31). The notification goes with the
 * run. Not exported: only Valo's own notification sends it.
 */
class ReadingPauseReceiver :
    BroadcastReceiver(),
    KoinComponent {

    private val scheduler: ModelWorkScheduler by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PAUSE) return
        val pending = goAsync()
        scope.launch {
            try {
                scheduler.pause()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.manikant.valo.reading.PAUSE"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
