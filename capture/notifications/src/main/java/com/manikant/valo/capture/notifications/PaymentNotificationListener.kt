package com.manikant.valo.capture.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.koin.android.ext.android.inject

/**
 * Receives every notification on the device once the user grants notification access (after the
 * in-app prominent disclosure, S6 onboarding). Only allow-listed bank and UPI apps get past
 * [NotificationSource.isAllowed]; for everything else not even the text is read.
 */
class PaymentNotificationListener : NotificationListenerService() {

    private val source: NotificationSource by inject()

    override fun onNotificationPosted(notification: StatusBarNotification) {
        if (source.isAllowed(notification.packageName)) source.onPosted(notification.toPosted())
    }

    /** Alerts already on screen when access is granted (or the listener restarts). */
    override fun onListenerConnected() {
        activeNotifications.orEmpty()
            .filter { source.isAllowed(it.packageName) }
            .forEach { source.onPosted(it.toPosted()) }
    }

    private fun StatusBarNotification.toPosted(): PostedNotification {
        val extras = notification.extras
        return PostedNotification(
            packageName = packageName,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().map { it.toString() },
            whenMillis = notification.`when`,
            postTimeMillis = postTime,
            isSummaryOrOngoing = isOngoing || notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
        )
    }
}
