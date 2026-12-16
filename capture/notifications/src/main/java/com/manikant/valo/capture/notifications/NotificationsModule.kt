package com.manikant.valo.capture.notifications

import com.manikant.valo.core.model.TransactionSource
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * The notification source, as itself (for [PaymentNotificationListener]) and as a
 * [TransactionSource] (for the ingest pipeline's `getAll<TransactionSource>()`). Needs a
 * [PaymentAppAllowList], which `:app` builds from the region packs' app lists.
 */
val notificationsModule = module {
    single { NotificationSource(androidContext(), get()) } bind TransactionSource::class
}
