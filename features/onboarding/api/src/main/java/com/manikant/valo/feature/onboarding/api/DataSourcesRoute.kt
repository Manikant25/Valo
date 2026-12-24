package com.manikant.valo.feature.onboarding.api

import kotlinx.serialization.Serializable

/**
 * C-04 Data sources (APP_SPEC §8.5): each capture source's live access, when it last captured
 * something and how to fix it, plus the notification app list and statement import. It lives with
 * onboarding's source setup (O-06, O-07), which it reuses; Settings opens it as a full screen.
 */
@Serializable
data object DataSourcesRoute
