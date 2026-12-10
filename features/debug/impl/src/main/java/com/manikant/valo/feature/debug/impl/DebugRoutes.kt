package com.manikant.valo.feature.debug.impl

import kotlinx.serialization.Serializable

/** The developer screens' own routes, nested under `DebugRoute`; nothing outside this module needs them. */
internal object DebugRoutes {

    @Serializable
    data object Hub

    @Serializable
    data object Sources
}
