package com.manikant.valo.feature.activity.api

import kotlinx.serialization.Serializable

/**
 * Quick add, the text and voice half of A-04 Add transaction (APP_SPEC §8.2): one sentence, typed
 * or said, read into a draft for the user to check. Saving to the ledger arrives with A-04.
 */
@Serializable
data object QuickAddRoute
