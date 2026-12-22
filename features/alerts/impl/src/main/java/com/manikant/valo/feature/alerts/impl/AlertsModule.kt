package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.feature.alerts.api.UnreadAlerts
import com.manikant.valo.feature.alerts.impl.store.AlertsStore
import com.manikant.valo.feature.alerts.impl.store.FileAlertsStore
import kotlinx.coroutines.Dispatchers
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.bind
import org.koin.dsl.module
import java.io.File
import kotlin.time.Clock

/** Alerts' Koin module, added to the graph by `:app`: the inbox (N-01, and the bell's badge). */
val alertsModule: Module = module {
    single<AlertsStore> {
        val context = androidContext()
        // Not backed up: alert ids and settings belong to this phone.
        FileAlertsStore(file = { File(context.noBackupFilesDir, "alerts/state.json") }, ioDispatcher = Dispatchers.IO)
    }
    single {
        AlertsInbox(pipeline = get(), store = get(), clock = Clock.System, workDispatcher = Dispatchers.Default)
    } bind UnreadAlerts::class
}
