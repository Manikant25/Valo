package com.manikant.valo.core.model

import kotlinx.coroutines.flow.Flow

/**
 * One app on the notification app list (APP_SPEC O-07, C-04).
 *
 * @property known on the active packs' allow-list of bank and payment apps: read unless the user
 *   turned it off. Any other app is read only once the user adds it.
 * @property read whether Valo reads this app's notifications now.
 */
data class NotificationApp(val packageName: String, val label: String, val known: Boolean, val read: Boolean)

/**
 * Which apps' notifications the notification source reads. Bound by the notification capture
 * module; screens reach it through this interface only. The list holds the known bank and payment
 * apps on this phone, then other apps that have posted a notification since access was granted
 * (only their package names are kept, never what they posted). SMS apps never appear.
 */
interface NotificationApps {
    /** The list, then every change (an app posts for the first time, or the user changes a switch). */
    val apps: Flow<List<NotificationApp>>

    suspend fun setRead(packageName: String, read: Boolean)
}
