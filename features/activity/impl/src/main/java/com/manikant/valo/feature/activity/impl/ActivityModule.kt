package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.data.money.HomeCurrencySource
import com.manikant.valo.core.data.quickadd.VoiceLanguages
import com.manikant.valo.core.data.time.TimeZoneSource
import com.manikant.valo.feature.activity.impl.quickadd.QuickAddViewModel
import com.manikant.valo.feature.activity.impl.receipt.ReceiptPhotoFiles
import com.manikant.valo.feature.activity.impl.receipt.ReceiptScanViewModel
import kotlinx.datetime.toLocalDateTime
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.util.Locale
import kotlin.time.Clock

/**
 * Activity's Koin module, added to the graph by `:app`: quick add's ViewModel, which listens in the
 * phone's English (or US English), A-01's list, read from the pipeline's ledger, and receipt
 * scanning's (#304), dated in the phone's time zone.
 */
val activityModule: Module = module {
    viewModel { ActivityViewModel(pipeline = get(), reports = get(), receiptPhotos = get()) }
    viewModel {
        QuickAddViewModel(
            reader = get(),
            voice = get(),
            languageTag = { VoiceLanguages.tagFor(Locale.getDefault()) },
            saver = get(),
        )
    }
    viewModel {
        val zone = get<TimeZoneSource>()
        ReceiptScanViewModel(
            reader = get(),
            saver = get(),
            homeCurrency = get<HomeCurrencySource>()::homeCurrency,
            today = { Clock.System.now().toLocalDateTime(zone.zone()).date },
            discard = ReceiptPhotoFiles(androidContext())::discard,
        )
    }
}
