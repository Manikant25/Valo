package com.manikant.valo.feature.alerts.impl.notify

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE
import androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.ui.money.defaultNumberingStyle
import com.manikant.valo.feature.alerts.api.AlertLaunch
import com.manikant.valo.feature.alerts.impl.AlertWording
import com.manikant.valo.feature.alerts.impl.R
import com.manikant.valo.feature.alerts.impl.engine.Alert
import com.manikant.valo.feature.alerts.impl.engine.AlertKind
import com.manikant.valo.feature.alerts.impl.store.AlertSettings
import com.manikant.valo.core.designsystem.R as DesignR

/**
 * Posts alerts as system notifications, one channel per kind (APP_SPEC §9). Every notification
 * is private on the lock screen, with a public version that only says "Valo has an update", unless
 * the user turned on amounts on the lock screen. Tapping one opens the app at the alert
 * ([AlertLaunch.EXTRA_ALERT_ID]).
 */
class AndroidAlertNotifier(
    private val context: Context,
    /** The user's numbering style, `null` when they never picked one. */
    private val storedNumbering: suspend () -> NumberingStyle?,
) : AlertNotifier {

    private val manager = NotificationManagerCompat.from(context)

    override fun canNotify(): Boolean = notificationsAllowed(context)

    @Suppress("MissingPermission") // canNotify() checks POST_NOTIFICATIONS first; posting can still be refused.
    override suspend fun post(alert: Alert, settings: AlertSettings) {
        if (!canNotify()) return
        createChannels()
        val numbering = storedNumbering() ?: defaultNumberingStyle(context.resources.configuration.locales[0])
        val words = AlertWording(context.resources) { MoneyFormat.format(it, numbering) }.words(alert)
        val channel = channelOf(alert.kind)
        val scam = alert.kind == AlertKind.SCAM
        val public = NotificationCompat.Builder(context, channel)
            .setSmallIcon(DesignR.drawable.ic_valo_mark_monochrome)
            .setContentTitle(context.getString(R.string.alert_public_text))
            .build()
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(DesignR.drawable.ic_valo_mark_monochrome)
            .setContentTitle(words.title)
            .setContentText(words.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(words.body))
            .setPriority(priorityOf(alert.kind))
            .setCategory(if (scam) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(if (settings.amountsOnLockScreen) VISIBILITY_PUBLIC else VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setGroup(channel)
            .setAutoCancel(true)
            .setContentIntent(openIntent(alert.id))
            .apply {
                actionOf(alert)?.let { (action, label) ->
                    addAction(0, context.getString(label), actionIntent(action, alert.id))
                }
            }
            .build()
        try {
            manager.notify(alert.id, NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // The permission was taken away between the check and the post: the alert stays in the inbox.
        }
    }

    private fun openIntent(alertId: String): PendingIntent {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
        launch.putExtra(AlertLaunch.EXTRA_ALERT_ID, alertId)
        launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            alertId.hashCode(),
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** The one button a kind gets (APP_SPEC W-04); a scam warning gets none: it should be read in full. */
    private fun actionOf(alert: Alert): Pair<String, Int>? = when (alert.kind) {
        AlertKind.PACE -> AlertActionReceiver.ACTION_SNOOZE_TODAY to R.string.alert_action_snooze_today
        AlertKind.DUE -> AlertActionReceiver.ACTION_REMIND_TOMORROW to R.string.alert_action_remind_tomorrow
        AlertKind.SCAM, AlertKind.REFUND -> null
    }

    private fun actionIntent(action: String, alertId: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        (action + alertId).hashCode(),
        Intent(context, AlertActionReceiver::class.java)
            .setAction(action)
            .putExtra(AlertActionReceiver.EXTRA_ALERT_ID, alertId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun createChannels() {
        manager.createNotificationChannelsCompat(
            listOf(
                channel(CHANNEL_SCAMS, NotificationManagerCompat.IMPORTANCE_HIGH, R.string.alert_channel_scams),
                channel(CHANNEL_DUES, NotificationManagerCompat.IMPORTANCE_DEFAULT, R.string.alert_channel_dues),
                channel(CHANNEL_PACE, NotificationManagerCompat.IMPORTANCE_LOW, R.string.alert_channel_pace),
                channel(CHANNEL_REFUNDS, NotificationManagerCompat.IMPORTANCE_DEFAULT, R.string.alert_channel_refunds),
            ),
        )
    }

    private fun channel(id: String, importance: Int, name: Int) =
        NotificationChannelCompat.Builder(id, importance).setName(context.getString(name)).build()

    companion object {
        const val CHANNEL_SCAMS = "valo.scams"
        const val CHANNEL_DUES = "valo.dues"
        const val CHANNEL_PACE = "valo.pace"
        const val CHANNEL_REFUNDS = "valo.refunds"

        /** Notifications are told apart by their tag, the alert's id. */
        internal const val NOTIFICATION_ID = 1

        fun channelOf(kind: AlertKind): String = when (kind) {
            AlertKind.SCAM -> CHANNEL_SCAMS
            AlertKind.DUE -> CHANNEL_DUES
            AlertKind.PACE -> CHANNEL_PACE
            AlertKind.REFUND -> CHANNEL_REFUNDS
        }

        private fun priorityOf(kind: AlertKind): Int = when (kind) {
            AlertKind.SCAM -> NotificationCompat.PRIORITY_HIGH
            AlertKind.PACE -> NotificationCompat.PRIORITY_LOW
            AlertKind.DUE, AlertKind.REFUND -> NotificationCompat.PRIORITY_DEFAULT
        }
    }
}

/** Whether Valo may post notifications: the Android 13+ permission and the app's switch in the system. */
internal fun notificationsAllowed(context: Context): Boolean {
    val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
}
