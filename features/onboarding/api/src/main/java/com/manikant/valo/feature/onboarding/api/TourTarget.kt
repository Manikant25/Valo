package com.manikant.valo.feature.onboarding.api

/**
 * What the tour after O-14 points at, in order (APP_SPEC O-14: Safe-to-spend → Owed → Ask Valo).
 * The screens that draw these elements mark them with `Modifier.spotlightTarget(target)`; the tour
 * finds them through `LocalSpotlightTargets`.
 */
enum class TourTarget {
    /** Home's Really yours card, which holds safe to spend today. */
    SafeToSpend,

    /** Home's Owed card. */
    Owed,

    /** The Valo button in the middle of the bottom bar (or at the top of the rail). */
    AskValo,
}
