package com.manikant.valo.feature.settings.impl

import android.content.Context
import com.manikant.valo.ai.modelstore.ModelStore
import com.manikant.valo.core.data.fx.DailyRates
import com.manikant.valo.feature.settings.impl.appearance.AppearanceViewModel
import com.manikant.valo.feature.settings.impl.brain.BrainViewModel
import com.manikant.valo.feature.settings.impl.data.BackupViewModel
import com.manikant.valo.feature.settings.impl.data.ContentResolverDocuments
import com.manikant.valo.feature.settings.impl.data.DeleteEverythingViewModel
import com.manikant.valo.feature.settings.impl.data.DocumentStreams
import com.manikant.valo.feature.settings.impl.data.ExportViewModel
import com.manikant.valo.feature.settings.impl.data.ReceiptPhotoViewModel
import com.manikant.valo.feature.settings.impl.data.ReceiptPhotosViewModel
import com.manikant.valo.feature.settings.impl.data.RestoreViewModel
import com.manikant.valo.feature.settings.impl.rates.DailyRatesViewModel
import com.manikant.valo.feature.settings.impl.region.RegionSettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/**
 * Settings's Koin module, added to the graph by `:app`: T-05 Valo's brain's ViewModel over the
 * model store (`:ai:modelstore`'s module, also added by `:app`), and Your data (T-07), which needs
 * `dataModule`'s `BackupRepository`, `SpreadsheetExportRepository` and `DeleteEverything`; files
 * the user picks are opened through the app's content resolver; a restore tells every bound
 * `BackupRestoredListener` (none is required). Send feedback over the beta
 * reports (`:core:datastore`'s feedback module). T-12's daily exchange rates over the preference
 * and `dataModule`'s `DailyRates`. Appearance's theme over the same preferences.
 */
val settingsModule: Module = module {
    viewModel { BrainViewModel(store = get(), ioDispatcher = Dispatchers.IO) }
    single<DocumentStreams> { ContentResolverDocuments(get<Context>().contentResolver) }
    viewModel { BackupViewModel(repository = get(), documents = get(), ioDispatcher = Dispatchers.IO) }
    viewModel {
        ExportViewModel(repository = get(), documents = get(), ioDispatcher = Dispatchers.IO)
    }
    viewModel {
        // The model stays unless the user ticks "Also delete Valo's brain" (#243 QA-63).
        val store = get<ModelStore>()
        DeleteEverythingViewModel(wipe = get(), modelFile = store::readyFile, ioDispatcher = Dispatchers.IO)
    }
    // Receipt photos (#304): the kept photos, and one by the id in its route.
    viewModel { ReceiptPhotosViewModel(photos = get()) }
    viewModel { params -> ReceiptPhotoViewModel(id = params.get(), photos = get()) }
    viewModel {
        RestoreViewModel(repository = get(), documents = get(), ioDispatcher = Dispatchers.IO, listeners = getAll())
    }
    viewModelOf(::SendFeedbackViewModel)
    // Region and currency (#243 QA-31): where the user may bank, the preferences and the profile.
    viewModelOf(::RegionSettingsViewModel)
    // T-01 Appearance: the theme preference (#243 QA-45).
    viewModelOf(::AppearanceViewModel)
    viewModel {
        DailyRatesViewModel(preferences = get(), latestDay = get<DailyRates>().rates.map { it.latestDay })
    }
}
