package com.manikant.valo.feature.accounts.impl

import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** Accounts's Koin module, added to the graph by `:app`. The data comes from `:core:data`'s `dataModule`. */
val accountsModule: Module = module {
    viewModelOf(::AccountsViewModel)
}
