package com.manikant.valo.feature.activity.impl

import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Activity's Koin module, added to the graph by `:app`. Empty while the screen is a shell:
 * the list's ViewModel arrives with A-01.
 */
val activityModule: Module = module {}
