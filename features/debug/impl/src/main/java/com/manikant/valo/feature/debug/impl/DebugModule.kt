package com.manikant.valo.feature.debug.impl

import com.manikant.valo.feature.debug.impl.hub.HubViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** The developer screens' Koin module; `:app` adds it, with `:core:data`'s, in debug builds only. */
val debugModule = module {
    viewModelOf(::HubViewModel)
}
