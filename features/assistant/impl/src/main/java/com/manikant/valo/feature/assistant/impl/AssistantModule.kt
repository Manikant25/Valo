package com.manikant.valo.feature.assistant.impl

import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Assistant's Koin module, added to the graph by `:app`. Empty while the screen is a shell:
 * the chat's ViewModel arrives with K-01 in S4.
 */
val assistantModule: Module = module {}
