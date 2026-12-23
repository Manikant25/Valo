package com.manikant.valo.feature.settings.impl

import com.manikant.valo.feature.settings.impl.brain.BrainViewModel
import kotlinx.coroutines.Dispatchers
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/**
 * Settings's Koin module, added to the graph by `:app`: T-05 Valo's brain's ViewModel over the
 * model store (`:ai:modelstore`'s module, also added by `:app`) and Send feedback's over the beta
 * reports (`:core:datastore`'s feedback module). The settings' own ViewModel arrives with T-01.
 */
val settingsModule: Module = module {
    viewModel { BrainViewModel(store = get(), ioDispatcher = Dispatchers.IO) }
    viewModelOf(::SendFeedbackViewModel)
}
