package com.manikant.valo.feature.accounts.api

import kotlinx.serialization.Serializable

/**
 * C-01 Accounts and cards (APP_SPEC §8.5): bank accounts, cards, UPI handles, wallets, pay-later
 * and cash. Type-safe Navigation Compose route.
 */
@Serializable
data object AccountsRoute

/**
 * Confirm your accounts and cards (APP_SPEC O-09): the same list and editor as [AccountsRoute], as
 * a full screen with a back arrow, for onboarding and the developer screens to open.
 */
@Serializable
data object AccountsConfirmRoute
