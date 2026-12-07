package com.manikant.valo.core.datastore

import androidx.datastore.preferences.preferencesDataStoreFile
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/**
 * Creating the DataStore is cheap: the file is resolved and read on DataStore's IO dispatcher on
 * the first collect, never on the thread that asks Koin for the repository.
 */
val dataStoreModule = module {
    single<AppPreferencesRepository> {
        val context = androidContext()
        DataStoreAppPreferencesRepository(
            createAppPreferencesDataStore { context.preferencesDataStoreFile(APP_PREFERENCES_FILE) },
        )
    }
}
