package com.manikant.valo.feature.settings.api

import kotlinx.serialization.Serializable

/**
 * T-01 Settings (APP_SPEC §8.7): opened from the avatar in the top bar. Type-safe Navigation
 * Compose route.
 */
@Serializable
data object SettingsRoute

/** T-05 Valo's brain (APP_SPEC §8.7): the download, its status, device check and licence. */
@Serializable
data object BrainRoute
