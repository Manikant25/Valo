package com.manikant.valo.feature.lock.impl

import android.os.SystemClock
import com.manikant.valo.feature.lock.api.AppLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.binds
import org.koin.dsl.module

/**
 * Lock's Koin module, added to the graph by `:app`. [AppLockController] is one per process, also
 * bound as the public [AppLock], and reads its setting on `Dispatchers.Default`. Background time is
 * measured on `elapsedRealtime`, which changing the phone's clock can't move.
 */
val lockModule: Module = module {
    single {
        AppLockController(
            preferences = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            now = SystemClock::elapsedRealtime,
        )
    } binds arrayOf(AppLock::class)
    viewModelOf(::LockViewModel)
    viewModelOf(::SecuritySettingsViewModel)
}
