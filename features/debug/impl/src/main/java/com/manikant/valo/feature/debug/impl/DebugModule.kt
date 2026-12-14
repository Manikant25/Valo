package com.manikant.valo.feature.debug.impl

import android.content.Context
import com.manikant.valo.feature.debug.impl.accounts.AccountLedgerViewModel
import com.manikant.valo.feature.debug.impl.accounts.AccountsViewModel
import com.manikant.valo.feature.debug.impl.hub.HubViewModel
import com.manikant.valo.feature.debug.impl.messages.MessageDetailViewModel
import com.manikant.valo.feature.debug.impl.messages.MessagesViewModel
import com.manikant.valo.feature.debug.impl.month.MonthViewModel
import com.manikant.valo.feature.debug.impl.playground.AssetPlaygroundAssets
import com.manikant.valo.feature.debug.impl.playground.ChatViewModel
import com.manikant.valo.feature.debug.impl.playground.ExtractViewModel
import com.manikant.valo.feature.debug.impl.playground.ModelViewModel
import com.manikant.valo.feature.debug.impl.playground.PlaygroundAssets
import com.manikant.valo.feature.debug.impl.playground.PlaygroundEngine
import com.manikant.valo.feature.debug.impl.review.ReviewViewModel
import com.manikant.valo.feature.debug.impl.sources.SourcesViewModel
import com.manikant.valo.feature.debug.impl.statement.ImportViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/**
 * The developer screens' Koin module; `:app` adds it, with `:core:data`'s, in debug builds only.
 * The LLM playground also needs a `PlaygroundRuntime`, which `:app` binds to LiteRT-LM.
 */
val debugModule = module {
    viewModelOf(::HubViewModel)
    viewModelOf(::SourcesViewModel)
    viewModelOf(::ImportViewModel)
    viewModelOf(::ReviewViewModel)
    viewModel { MonthViewModel(get(), Dispatchers.Default) }
    viewModelOf(::AccountsViewModel)
    viewModel { (id: String) -> AccountLedgerViewModel(id, get()) }
    viewModelOf(::MessagesViewModel)
    viewModel { (id: String) -> MessageDetailViewModel(id, get()) }

    single { PlaygroundEngine(get(), CoroutineScope(SupervisorJob() + Dispatchers.IO)) }
    single<PlaygroundAssets> { AssetPlaygroundAssets(get<Context>().assets) }
    viewModel { ModelViewModel(get(), get(), Dispatchers.IO) }
    viewModel { ChatViewModel(get(), get(), Dispatchers.IO) }
    viewModel { ExtractViewModel(get(), get(), get(), get(), Dispatchers.IO) }
}
