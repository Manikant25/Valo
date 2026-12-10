package com.manikant.valo.capture.sms

import com.manikant.valo.core.model.TransactionSource
import kotlinx.coroutines.Dispatchers
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * The SMS source, as itself (for [SmsReceiver]) and as a [TransactionSource]. Only the `full`
 * flavor of `:app` includes this module.
 */
val smsModule = module {
    single { SmsSource(androidContext(), Dispatchers.IO) } bind TransactionSource::class
}
