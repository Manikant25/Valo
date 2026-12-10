package com.manikant.valo.feature.onboarding.impl

import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Onboarding's Koin module, added to the graph by `:app`. Empty while the screen is a shell:
 * the steps and their saved progress arrive with onboarding in S6.
 */
val onboardingModule: Module = module {}
