package com.manikant.valo.feature.assistant.impl

import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/**
 * Assistant's Koin module, added to the graph by `:app`. The runtime and the notes come from
 * `:core:data`'s `dataModule`.
 */
val assistantModule: Module = module {
    viewModel { ChatViewModel(runtime = get()) }
    viewModel { WhatValoKnowsViewModel(repository = get()) }
}
