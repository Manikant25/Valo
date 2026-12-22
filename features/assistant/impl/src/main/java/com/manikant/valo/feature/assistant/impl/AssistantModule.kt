package com.manikant.valo.feature.assistant.impl

import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/**
 * Assistant's Koin module, added to the graph by `:app`. The runtime, the notes and the safety
 * gate come from `:core:data`'s `dataModule`.
 */
val assistantModule: Module = module {
    viewModel { ChatViewModel(runtime = get(), history = get()) }
    viewModel { WhatValoKnowsViewModel(repository = get()) }
    // The shared message (W-03), if any, comes from the route.
    viewModel { params -> ScamCheckViewModel(safety = get(), shared = params.getOrNull()) }
}
