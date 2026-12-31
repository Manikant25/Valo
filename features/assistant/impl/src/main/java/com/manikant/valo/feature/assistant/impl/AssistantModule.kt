package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.data.notify.NoticeSwitches
import com.manikant.valo.core.data.quickadd.VoiceLanguages
import com.manikant.valo.feature.assistant.api.ChatThreadOpener
import com.manikant.valo.feature.assistant.impl.notify.AndroidAnswerNotices
import com.manikant.valo.feature.assistant.impl.notify.AnswerNotices
import org.koin.android.ext.koin.androidApplication
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.util.Locale

/**
 * Assistant's Koin module, added to the graph by `:app`. The runtime, the notes and the safety
 * gate come from `:core:data`'s `dataModule`, and so does the on-device voice input, which listens
 * in the phone's English (or US English), and the offline voice and "Read answers aloud" switch
 * that read answers out.
 */
val assistantModule: Module = module {
    // The history screen tells the chat what it opened or deleted.
    single { ChatSwitch() }
    // An "answer ready" notification opens its conversation through the shell (#292).
    single<ChatThreadOpener> { get<ChatSwitch>().opener }
    // Follows the "Answers ready" switch in Alerts' settings, when the graph has it.
    single<AnswerNotices> {
        AndroidAnswerNotices(androidApplication(), switches = getOrNull<NoticeSwitches>() ?: NoticeSwitches.ON)
    }
    viewModel {
        ChatViewModel(runtime = get(), history = get(), switch = get(), trace = SystemChatTrace, answers = get())
    }
    viewModel { ChatVoiceViewModel(voice = get(), languageTag = { VoiceLanguages.tagFor(Locale.getDefault()) }) }
    // Answers are English for now: read in the phone's English voice, or US English.
    viewModel {
        ChatReadAloudViewModel(
            speech = get(),
            setting = get(),
            languageTag = { VoiceLanguages.tagFor(Locale.getDefault()) },
        )
    }
    viewModel { ChatHistoryViewModel(history = get(), switch = get()) }
    viewModel { WhatValoKnowsViewModel(repository = get()) }
    // The shared message (W-03), if any, comes from the route.
    viewModel { params -> ScamCheckViewModel(safety = get(), shared = params.getOrNull()) }
}
