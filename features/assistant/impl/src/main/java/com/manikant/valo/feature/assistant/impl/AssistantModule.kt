package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.data.quickadd.VoiceLanguages
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.util.Locale

/**
 * Assistant's Koin module, added to the graph by `:app`. The runtime, the notes and the safety
 * gate come from `:core:data`'s `dataModule`, and so does the on-device voice input, which listens
 * in the phone's English (or US English).
 */
val assistantModule: Module = module {
    // The history screen tells the chat what it opened or deleted.
    single { ChatSwitch() }
    viewModel { ChatViewModel(runtime = get(), history = get(), switch = get(), trace = SystemChatTrace) }
    viewModel { ChatVoiceViewModel(voice = get(), languageTag = { VoiceLanguages.tagFor(Locale.getDefault()) }) }
    viewModel { ChatHistoryViewModel(history = get(), switch = get()) }
    viewModel { WhatValoKnowsViewModel(repository = get()) }
    // The shared message (W-03), if any, comes from the route.
    viewModel { params -> ScamCheckViewModel(safety = get(), shared = params.getOrNull()) }
}
