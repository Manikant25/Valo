package com.manikant.valo.feature.lock.impl

import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Lock's Koin module, added to the graph by `:app`. Empty while the screen is a shell:
 * BiometricPrompt and the lock timeout arrive with L-01.
 */
val lockModule: Module = module {}
