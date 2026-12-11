package com.manikant.valo.feature.plan.impl

import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Plan's Koin module, added to the graph by `:app`. Empty while the screen is a shell:
 * the overview's ViewModel arrives with P-01.
 */
val planModule: Module = module {}
