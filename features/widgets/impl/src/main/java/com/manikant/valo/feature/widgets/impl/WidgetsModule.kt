package com.manikant.valo.feature.widgets.impl

import androidx.datastore.preferences.preferencesDataStoreFile
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.ui.money.defaultNumberingStyle
import com.manikant.valo.feature.widgets.impl.glance.DefaultWidgetInputsSource
import com.manikant.valo.feature.widgets.impl.glance.WidgetInputsSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.datetime.TimeZone
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import java.util.Locale
import kotlin.time.Clock

/**
 * The widget's Koin module, added to the graph by `:app`: its option (hide amounts), its inputs
 * from the ledger and preferences, the updater that redraws it, and the options screen's
 * ViewModel. Every definition is created on first use; nothing touches disk at startup.
 */
val widgetsModule: Module = module {
    single<WidgetSettingsRepository> {
        val context = androidContext()
        DataStoreWidgetSettingsRepository(
            createWidgetSettingsDataStore { context.preferencesDataStoreFile(WIDGET_SETTINGS_FILE) },
        )
    }
    single<WidgetInputsSource> {
        DefaultWidgetInputsSource(
            safeToSpend = get(),
            preferences = get<AppPreferencesRepository>().preferences,
            settings = get(),
            clock = Clock.System,
            timeZone = { TimeZone.currentSystemDefault() },
            localeNumbering = { defaultNumberingStyle(Locale.getDefault()) },
        )
    }
    single<WidgetUpdater> {
        FlowWidgetUpdater.create(
            context = androidContext(),
            inputs = get<WidgetInputsSource>().inputs,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
    }
    viewModelOf(::WidgetsViewModel)
}
