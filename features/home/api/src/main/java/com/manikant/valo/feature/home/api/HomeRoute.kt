package com.manikant.valo.feature.home.api

import kotlinx.serialization.Serializable

/** H-01 Home (APP_SPEC §8.1). Type-safe Navigation Compose route. */
@Serializable
data object HomeRoute

/** H-03 Coverage and unexplained money: a full screen that opens from Home's coverage meter. */
@Serializable
data object HomeCoverageRoute

/**
 * H-04 Monthly review: last month's facts and Valo's paragraph about them, a full screen that opens
 * from Home's month header and from the review's notification on the 1st.
 */
@Serializable
data object HomeMonthlyReviewRoute

/** The Trends page: charts of the user's spending trends, a full screen that opens from Home's Trends card. */
@Serializable
data object HomeTrendsRoute
