package com.manikant.valo.feature.settings.impl

import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Settings's Koin module, added to the graph by `:app`. Empty while the screen is a shell:
 * the settings' ViewModel arrives with T-01.
 */
val settingsModule: Module = module {}
