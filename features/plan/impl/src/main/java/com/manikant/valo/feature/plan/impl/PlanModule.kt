package com.manikant.valo.feature.plan.impl

import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** Plan's Koin module, added to the graph by `:app`. The data comes from `:core:data`'s `dataModule`. */
val planModule: Module = module {
    viewModelOf(::PlanViewModel)
}
