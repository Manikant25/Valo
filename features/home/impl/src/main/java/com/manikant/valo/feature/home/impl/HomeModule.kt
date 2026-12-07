package com.manikant.valo.feature.home.impl

import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** Home's Koin module, added to the graph by `:app`. */
val homeModule = module {
    viewModelOf(::HomeViewModel)
}
