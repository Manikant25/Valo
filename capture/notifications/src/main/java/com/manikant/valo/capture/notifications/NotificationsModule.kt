package com.manikant.valo.capture.notifications

import android.provider.Telephony
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.manikant.valo.core.model.NotificationApps
import com.manikant.valo.core.model.TransactionSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * The notification source, as itself (for [PaymentNotificationListener]) and as a
 * [TransactionSource] (for the ingest pipeline's `getAll<TransactionSource>()`), and the user's
 * choice of apps ([NotificationApps], for onboarding's O-07 and Data sources) in its own DataStore
 * file. Needs a [PaymentAppAllowList], which `:app` builds from the region packs' app lists.
 */
val notificationsModule = module {
    single<NotificationAppStore> {
        val context = androidContext()
        DataStoreNotificationAppStore(
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
                produceFile = { context.preferencesDataStoreFile(NOTIFICATION_APPS_FILE) },
            ),
        )
    }
    single {
        NotificationSource(androidContext(), get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.Default))
    } bind TransactionSource::class
    single<NotificationApps> {
        val context = androidContext()
        DeviceNotificationApps(
            packageManager = context.packageManager,
            allowList = get(),
            store = get(),
            defaultSmsPackage = { Telephony.Sms.getDefaultSmsPackage(context) },
            ioDispatcher = Dispatchers.IO,
        )
    }
}
