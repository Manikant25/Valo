package com.manikant.valo.di

import android.util.Log
import com.manikant.valo.BuildConfig
import com.manikant.valo.ai.modelstore.modelStoreModule
import com.manikant.valo.capture.notifications.notificationsModule
import com.manikant.valo.capture.statements.statementsModule
import com.manikant.valo.core.data.dataModule
import com.manikant.valo.core.database.databaseModule
import com.manikant.valo.core.datastore.dataStoreModule
import com.manikant.valo.core.datastore.feedback.feedbackModule
import com.manikant.valo.core.security.securityModule
import com.manikant.valo.debug.DeveloperScreens
import com.manikant.valo.debug.ModelRuntime
import com.manikant.valo.feature.accounts.impl.accountsModule
import com.manikant.valo.feature.activity.impl.activityModule
import com.manikant.valo.feature.alerts.impl.alertsModule
import com.manikant.valo.feature.assistant.impl.assistantModule
import com.manikant.valo.feature.home.impl.homeModule
import com.manikant.valo.feature.lock.impl.lockModule
import com.manikant.valo.feature.onboarding.impl.onboardingModule
import com.manikant.valo.feature.plan.impl.planModule
import com.manikant.valo.feature.settings.impl.settingsModule
import com.manikant.valo.feature.widgets.impl.widgetsModule
import com.manikant.valo.shell.ShellViewModel
import com.manikant.valo.shortcuts.PublishShortcutsTask
import com.manikant.valo.startup.LoadAppLockTask
import com.manikant.valo.startup.LoadHomeSnapshotTask
import com.manikant.valo.startup.LoadOnboardingTask
import com.manikant.valo.startup.StartWidgetUpdatesTask
import com.manikant.valo.startup.StartupLogger
import com.manikant.valo.startup.StartupTask
import com.manikant.valo.startup.StartupViewModel
import com.manikant.valo.startup.UnlockDatabaseTask
import com.manikant.valo.theme.DisplayPreferences
import com.manikant.valo.theme.LoadDisplayPreferencesTask
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

/** `Dispatchers.Default`, injected so tests can swap in a test dispatcher. */
val DefaultDispatcher = named("DefaultDispatcher")

/** Process-wide scope for work that outlives any screen, such as observing preferences. */
val ApplicationScope = named("ApplicationScope")

/**
 * `:app`'s own definitions. Startup work is contributed as `StartupTask` bindings and collected
 * with `getAll()`, so adding a task never touches [StartupViewModel]. Koin gives no ordering
 * guarantee for `getAll()`: each task must be independent of the others.
 */
val appModule = module {
    single<CoroutineDispatcher>(DefaultDispatcher) { Dispatchers.Default }
    single(ApplicationScope) { CoroutineScope(SupervisorJob() + get<CoroutineDispatcher>(DefaultDispatcher)) }
    single<StartupLogger> { StartupLogger { Log.w("Startup", it) } }
    single { DisplayPreferences(preferences = get(), scope = get(ApplicationScope)) }

    factoryOf(::LoadDisplayPreferencesTask) bind StartupTask::class
    factoryOf(::UnlockDatabaseTask) bind StartupTask::class
    factoryOf(::LoadHomeSnapshotTask) bind StartupTask::class
    factoryOf(::PublishShortcutsTask) bind StartupTask::class
    factoryOf(::StartWidgetUpdatesTask) bind StartupTask::class
    factoryOf(::LoadAppLockTask) bind StartupTask::class
    factoryOf(::LoadOnboardingTask) bind StartupTask::class
    viewModel {
        // Made on the work dispatcher, with what each task needs (QA-73): not on the main thread.
        val scope = this
        StartupViewModel(
            tasks = { scope.getAll<StartupTask>() },
            workDispatcher = get(DefaultDispatcher),
            logger = get(),
        )
    }
    viewModelOf(::ShellViewModel)
}

/**
 * The whole graph, started in `ValoApplication`: `:app` plus one module per core, capture and
 * `:impl` module, plus the flavor's own ([flavorModules]: the SMS source in `full`), the on-device
 * model's runtime ([ModelRuntime.modules]: LiteRT-LM in debug builds, none in release) and, in
 * debug builds, the developer screens' ([DeveloperScreens.modules]). Definitions are lazy, so
 * listing a module here costs nothing until something asks for it.
 */
val valoModules: List<Module> = listOf(
    appModule,
    dataStoreModule(debugBuild = BuildConfig.DEBUG),
    feedbackModule(appVersion = BuildConfig.VERSION_NAME),
    securityModule,
    databaseModule,
    dataModule,
    regionsModule,
    notificationsModule,
    statementsModule,
    homeModule,
    activityModule,
    assistantModule,
    planModule,
    accountsModule,
    alertsModule,
    settingsModule,
    lockModule,
    onboardingModule,
    widgetsModule,
    modelStoreModule,
) + flavorModules + ModelRuntime.modules + DeveloperScreens.modules
