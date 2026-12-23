package com.manikant.valo.core.datastore

import androidx.datastore.preferences.preferencesDataStoreFile
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Creating the DataStore is cheap: the file is resolved and read on DataStore's IO dispatcher on
 * the first collect, never on the thread that asks Koin for the repository.
 *
 * [debugBuild]: debug builds keep the app lock's on/off under their own key, so the lock starts off
 * in a debug build even where a release build of the same data turned it on. Debug builds are
 * installed, re-installed and driven from adb all day, and a lock in the way of that helps no one.
 * The lock can still be turned on in a debug build to test it.
 */
fun dataStoreModule(debugBuild: Boolean): Module = module {
    single<AppPreferencesRepository> {
        val context = androidContext()
        val appLockKey = if (debugBuild) DEBUG_APP_LOCK_KEY else DataStoreAppPreferencesRepository.Keys.APP_LOCK_ENABLED
        DataStoreAppPreferencesRepository(
            createAppPreferencesDataStore { context.preferencesDataStoreFile(APP_PREFERENCES_FILE) },
            appLockKey = appLockKey,
        )
    }
}
