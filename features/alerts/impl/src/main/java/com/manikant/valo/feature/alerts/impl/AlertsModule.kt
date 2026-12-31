package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.llm.ReadingNotice
import com.manikant.valo.core.data.notify.NoticeSwitches
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.portability.ArchiveSettingsSection
import com.manikant.valo.core.data.review.MonthlyReviewRepository
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.feature.alerts.api.AlertPreferences
import com.manikant.valo.feature.alerts.api.UnreadAlerts
import com.manikant.valo.feature.alerts.impl.notify.AlertNotifier
import com.manikant.valo.feature.alerts.impl.notify.AlertsChecker
import com.manikant.valo.feature.alerts.impl.notify.AlertsWatcher
import com.manikant.valo.feature.alerts.impl.notify.AndroidAlertNotifier
import com.manikant.valo.feature.alerts.impl.notify.DailyCheckScheduler
import com.manikant.valo.feature.alerts.impl.notify.WorkManagerDailyCheckScheduler
import com.manikant.valo.feature.alerts.impl.reading.AndroidReadingNotice
import com.manikant.valo.feature.alerts.impl.review.AndroidMonthlyReviewNotifier
import com.manikant.valo.feature.alerts.impl.review.MonthlyReviewChecker
import com.manikant.valo.feature.alerts.impl.review.MonthlyReviewNotifier
import com.manikant.valo.feature.alerts.impl.review.MonthlyReviewScheduler
import com.manikant.valo.feature.alerts.impl.review.ReviewFactsSource
import com.manikant.valo.feature.alerts.impl.review.WorkManagerMonthlyReviewScheduler
import com.manikant.valo.feature.alerts.impl.store.AlertsArchiveSection
import com.manikant.valo.feature.alerts.impl.store.AlertsStore
import com.manikant.valo.feature.alerts.impl.store.FileAlertsStore
import com.manikant.valo.feature.alerts.impl.store.StoreAlertPreferences
import com.manikant.valo.feature.alerts.impl.store.StoreNoticeSwitches
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module
import java.io.File
import kotlin.time.Clock

/**
 * Alerts' Koin module, added to the graph by `:app`: the inbox (N-01, and the bell's badge), the
 * checks that post notifications, the monthly review's notification on the 1st, the alert
 * switches for onboarding ([AlertPreferences]), and the screens' ViewModels. `:app` calls
 * [startAlerts] once the graph is up.
 */
val alertsModule: Module = module {
    single<AlertsStore> {
        val context = androidContext()
        // Not backed up: alert ids and settings belong to this phone.
        FileAlertsStore(file = { File(context.noBackupFilesDir, "alerts/state.json") }, ioDispatcher = Dispatchers.IO)
    }
    single {
        AlertsInbox(pipeline = get(), store = get(), clock = Clock.System, workDispatcher = Dispatchers.Default)
    } bind UnreadAlerts::class
    // The same switches for onboarding's notifications step (O-13).
    single<AlertPreferences> { StoreAlertPreferences(store = get()) }
    // The alerts' settings travel in backups (#243 QA-63).
    single { AlertsArchiveSection(store = get()) } bind ArchiveSettingsSection::class
    single<AlertNotifier> {
        val preferences = get<AppPreferencesRepository>()
        AndroidAlertNotifier(androidContext()) { preferences.preferences.first().numberingStyle }
    }
    single { AlertsChecker(store = get(), notifier = get(), clock = Clock.System) }
    single<DailyCheckScheduler> { WorkManagerDailyCheckScheduler(androidContext(), Clock.System) }
    single<MonthlyReviewNotifier> { AndroidMonthlyReviewNotifier(androidContext()) }
    // The ongoing notification of background reading (#292), next to the alert channels.
    single<ReadingNotice> { AndroidReadingNotice(androidContext()) }
    // The switches for it and for "answer ready", on the alert settings screen (#292).
    single<NoticeSwitches> { StoreNoticeSwitches(store = get()) }
    single<ReviewFactsSource> {
        val pipeline = get<PipelineRepository>()
        val reviews = get<MonthlyReviewRepository>()
        // The notification has no amounts, so any style will do. Never about a generator persona.
        ReviewFactsSource {
            if (pipeline.state.value.fixture != null) null else reviews.facts(NumberingStyle.International)
        }
    }
    single<MonthlyReviewScheduler> { WorkManagerMonthlyReviewScheduler(androidContext(), Clock.System) }
    single {
        MonthlyReviewChecker(store = get(), notifier = get(), facts = get(), clock = Clock.System, scheduler = get())
    }
    single {
        AlertsWatcher(
            pipeline = get(),
            store = get(),
            checker = get(),
            scheduler = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            reviewScheduler = get(),
        )
    }
    viewModel { AlertsViewModel(inbox = get(), store = get()) }
    viewModel { params -> ScamWarningViewModel(alertId = params.get(), inbox = get(), safety = get()) }
    viewModel { AlertSettingsViewModel(store = get()) }
}

/** Starts the alert checks for the life of the process; `:app` calls it once, after Koin starts. */
fun Koin.startAlerts() {
    // Off the main thread: the watcher's dependencies open files as they are made.
    CoroutineScope(Dispatchers.Default).launch { get<AlertsWatcher>().start() }
}
