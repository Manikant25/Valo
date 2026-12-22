package com.manikant.valo.startup

import com.manikant.valo.feature.widgets.impl.WidgetUpdater

/**
 * Starts redrawing the safe-to-spend widget (W-01) when the ledger changes while Valo runs. Returns
 * at once; with no widget placed, nothing is watched.
 */
class StartWidgetUpdatesTask(private val updater: WidgetUpdater) : StartupTask {
    override suspend fun run() = updater.start()
}
