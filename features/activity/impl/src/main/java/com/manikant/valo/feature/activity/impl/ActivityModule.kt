package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.data.quickadd.VoiceLanguages
import com.manikant.valo.feature.activity.impl.quickadd.QuickAddViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import java.util.Locale

/**
 * Activity's Koin module, added to the graph by `:app`: quick add's ViewModel, which listens in the
 * phone's English (or US English), and A-01's list, read from the pipeline's ledger.
 */
val activityModule: Module = module {
    viewModelOf(::ActivityViewModel)
    viewModel {
        QuickAddViewModel(
            reader = get(),
            voice = get(),
            languageTag = { VoiceLanguages.tagFor(Locale.getDefault()) },
            saver = get(),
        )
    }
}
