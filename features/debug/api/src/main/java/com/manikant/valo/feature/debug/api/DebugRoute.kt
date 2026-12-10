package com.manikant.valo.feature.debug.api

import kotlinx.serialization.Serializable

/**
 * T-11 Developer (APP_SPEC §8.7), debug builds only: the S2 pipeline from raw message to ledger
 * and monthly totals. `:app` links this feature with `debugImplementation`, so release builds
 * don't contain it.
 */
@Serializable
data object DebugRoute
