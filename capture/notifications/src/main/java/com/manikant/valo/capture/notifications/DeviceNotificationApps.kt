package com.manikant.valo.capture.notifications

import android.content.pm.PackageManager
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.core.model.NotificationApps
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * [NotificationApps] on this phone: the known bank and payment apps that are installed, then the
 * other apps that have posted since access was granted ([notificationAppList]).
 *
 * No `QUERY_ALL_PACKAGES`: Valo never lists what is installed. It asks the package manager about
 * single package names only: the allow-listed ones, which `:app`'s manifest names in its
 * `<queries>` block (so their labels resolve), and apps that posted a notification, which Android
 * makes visible to the notification listener they posted to. A name that doesn't resolve is shown
 * as is.
 */
internal class DeviceNotificationApps(
    private val packageManager: PackageManager,
    private val allowList: PaymentAppAllowList,
    private val store: NotificationAppStore,
    private val defaultSmsPackage: () -> String?,
    private val ioDispatcher: CoroutineDispatcher,
) : NotificationApps {

    override val apps: Flow<List<NotificationApp>> = store.choice.map { choice ->
        withContext(ioDispatcher) { notificationAppList(allowList, choice, defaultSmsPackage(), ::label) }
    }

    override suspend fun setRead(packageName: String, read: Boolean) {
        // An SMS app's notifications are the user's personal messages: never added.
        if (read && allowList.isSmsApp(packageName, defaultSmsPackage())) return
        store.update { it.withRead(packageName, read, known = packageName in allowList.packages) }
    }

    /** The app's name, or `null` when it isn't installed or Valo can't see it. */
    private fun label(packageName: String): String? = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}

/**
 * The notification app list (O-07, C-04), from package names only:
 * - **Known apps** (the allow-list) that are on this phone ([label] resolves) or have posted: read
 *   unless the user turned them off. Known apps that aren't installed are left out.
 * - **Other apps** that have posted since access was granted, or that the user added: read only
 *   once added. SMS apps never appear.
 *
 * Known apps come first, by name; then the other apps, the ones read first, by name.
 */
internal fun notificationAppList(
    allowList: PaymentAppAllowList,
    choice: NotificationAppChoice,
    defaultSmsPackage: String?,
    label: (String) -> String?,
): List<NotificationApp> {
    val known = allowList.packages.mapNotNull { packageName ->
        val name = label(packageName)
        if (name == null && packageName !in choice.seen) return@mapNotNull null
        NotificationApp(packageName, name ?: packageName, known = true, read = packageName !in choice.removed)
    }
    val others = (choice.seen + choice.added)
        .filter { it !in allowList.packages && !allowList.isSmsApp(it, defaultSmsPackage) }
        .map { packageName ->
            NotificationApp(
                packageName,
                label(packageName) ?: packageName,
                known = false,
                read =
                packageName in choice.added,
            )
        }
    return known.sortedBy { it.label.lowercase() } +
        others.sortedWith(compareByDescending<NotificationApp> { it.read }.thenBy { it.label.lowercase() })
}

/** [this] with [packageName] read or not: a [known] app is turned off or back on, any other added or taken out. */
internal fun NotificationAppChoice.withRead(packageName: String, read: Boolean, known: Boolean): NotificationAppChoice =
    if (known) {
        copy(removed = if (read) removed - packageName else removed + packageName)
    } else {
        copy(added = if (read) added + packageName else added - packageName)
    }
