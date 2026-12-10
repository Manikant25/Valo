package com.manikant.valo.feature.lock.api

import kotlinx.serialization.Serializable

/**
 * L-01 App lock (APP_SPEC §3): the unlock screen shown before any amount when app lock is on.
 * Type-safe Navigation Compose route.
 */
@Serializable
data object LockRoute
