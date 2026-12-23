package com.manikant.valo.feature.settings.api

import kotlinx.serialization.Serializable

/**
 * Send feedback (beta, PLAN S6): the saved "looks wrong" reports and a note, shared through the
 * share sheet. Opened from Settings.
 */
@Serializable
data object SendFeedbackRoute
