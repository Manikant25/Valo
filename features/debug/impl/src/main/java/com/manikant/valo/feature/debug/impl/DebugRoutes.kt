package com.manikant.valo.feature.debug.impl

import kotlinx.serialization.Serializable

/** The developer screens' own routes, nested under `DebugRoute`; nothing outside this module needs them. */
internal object DebugRoutes {

    @Serializable
    data object Hub

    @Serializable
    data object Sources

    @Serializable
    data object Messages

    @Serializable
    data class Message(val id: String)

    @Serializable
    data object Accounts

    @Serializable
    data class Account(val id: String)

    @Serializable
    data object Month

    @Serializable
    data object Review

    @Serializable
    data object Import

    @Serializable
    data object Playground

    @Serializable
    data object SpotCheck
}
