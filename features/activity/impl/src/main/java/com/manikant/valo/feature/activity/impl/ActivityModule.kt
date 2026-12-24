package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.data.quickadd.VoiceLanguages
import com.manikant.valo.feature.activity.impl.quickadd.QuickAddViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.util.Locale

/**
 * Activity's Koin module, added to the graph by `:app`: quick add's ViewModel, which listens in the
 * phone's English (or US English). The list's ViewModel arrives with A-01.
 */
val activityModule: Module = module {
    viewModel {
        QuickAddViewModel(
            reader = get(),
            voice = get(),
            languageTag = { VoiceLanguages.tagFor(Locale.getDefault()) },
            saver = get(),
        )
    }
}
