package com.manikant.valo.feature.debug.impl.ui

import kotlinx.coroutines.flow.SharingStarted

/** Survives a configuration change without restarting the upstream flow. */
private const val STOP_TIMEOUT_MILLIS = 5_000L

/** How the developer screens share their state. */
internal val WHILE_SUBSCRIBED = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS)
