package com.manikant.valo.feature.assistant.api

import kotlinx.serialization.Serializable

/**
 * K-03 Scam check (APP_SPEC §8.3): paste a message, or share one to Valo from another app (W-03),
 * and get the rules-based detector's verdict. [text] is the shared message, checked as soon as
 * the screen opens; null opens an empty field. Opened as a full screen with a back arrow.
 */
@Serializable
data class ScamCheckRoute(val text: String? = null) {
    companion object {
        /** Longer than any SMS or chat message; a longer shared text is cut here. */
        const val MAX_LENGTH = 5_000
    }
}
