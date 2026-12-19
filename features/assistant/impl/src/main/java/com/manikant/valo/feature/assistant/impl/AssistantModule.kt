package com.manikant.valo.feature.assistant.impl

import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Assistant's Koin module, added to the graph by `:app`. The runtime comes from `:core:data`'s `dataModule`. */
val assistantModule: Module = module {
    viewModel { ChatViewModel(runtime = get()) }
}
