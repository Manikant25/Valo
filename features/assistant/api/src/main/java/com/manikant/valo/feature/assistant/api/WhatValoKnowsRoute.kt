package com.manikant.valo.feature.assistant.api

import kotlinx.serialization.Serializable

/**
 * K-04 "What Valo knows" (APP_SPEC §6, §8.3): the user's notes, each editable, and "Forget
 * everything about me". Opened from the chat as a full screen with a back arrow.
 */
@Serializable
data object WhatValoKnowsRoute
