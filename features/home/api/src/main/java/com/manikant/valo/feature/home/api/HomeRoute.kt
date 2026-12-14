package com.manikant.valo.feature.home.api

import kotlinx.serialization.Serializable

/** H-01 Home (APP_SPEC §8.1). Type-safe Navigation Compose route. */
@Serializable
data object HomeRoute

/** H-03 Coverage and unexplained money: a full screen that opens from Home's coverage meter. */
@Serializable
data object HomeCoverageRoute
