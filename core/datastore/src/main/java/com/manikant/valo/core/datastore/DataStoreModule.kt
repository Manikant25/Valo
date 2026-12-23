package com.manikant.valo.core.datastore

import androidx.datastore.preferences.preferencesDataStoreFile
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Creating the DataStore is cheap: the file is resolved and read on DataStore's IO dispatcher on
 * the first collect, never on the thread that asks Koin for the repository.
 *
 * [debugBuild]: debug builds keep the app lock's on/off and "Block screenshots" under their own keys,
 * so both start off in a debug build even where a release build of the same data turned them on.
 * Debug builds are installed, re-installed, recorded and driven from adb all day, and a lock prompt
 * or blanked screen recordings get in the way. Both can still be turned on in a debug build to test them.
 */
fun dataStoreModule(debugBuild: Boolean): Module = module {
    single<AppPreferencesRepository> {
        val context = androidContext()
        DataStoreAppPreferencesRepository(
            createAppPreferencesDataStore { context.preferencesDataStoreFile(APP_PREFERENCES_FILE) },
            debugBuild = debugBuild,
        )
    }
    // Its own file: one DataStore per file per process.
    single<ModelSetupPreferences> {
        val context = androidContext()
        DataStoreModelSetupPreferences(
            createAppPreferencesDataStore { context.preferencesDataStoreFile(MODEL_SETUP_FILE) },
        )
    }
}
