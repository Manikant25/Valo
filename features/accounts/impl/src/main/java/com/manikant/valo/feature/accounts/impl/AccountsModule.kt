package com.manikant.valo.feature.accounts.impl

import kotlinx.coroutines.Dispatchers
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Accounts's Koin module, added to the graph by `:app`. The data comes from `:core:data`'s `dataModule`. */
val accountsModule: Module = module {
    viewModel { AccountsViewModel(pipeline = get(), worker = Dispatchers.Default) }
}
