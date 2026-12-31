package com.manikant.valo.feature.assistant.impl.notify

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.manikant.valo.core.data.notify.NoticeSwitches
import com.manikant.valo.feature.assistant.api.AssistantThreadLink
import com.manikant.valo.feature.assistant.impl.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.manikant.valo.core.designsystem.R as DesignR

/**
 * [AnswerNotices] on Android (#292).
 *
 * **Keeping the answer alive.** While a question runs, Valo leaving the screen (an activity paused
 * with none resumed) starts [AnswerService], a short foreground service, so the system keeps the
 * app, and the model's process bound to it, until the answer ends. Started at the pause, while
 * Valo is still allowed to start one, rather than when the question starts: so no ongoing
 * notification appears while the user is in the app. Coming back, or the answer ending, stops it.
 *
 * **Answer ready.** One notification per conversation (tagged with its id), updated rather than
 * stacked, on the "Answers ready" channel. Private on the lock screen: the public version only
 * says "Valo has your answer"; the private one may show the question, never the answer's figures.
 * Tapping it opens `valo://assistant/<id>` in Valo.
 *
 * Both follow the user's "Answers ready" switch ([NoticeSwitches.answersReady]): off, nothing is
 * posted and no service starts; the answer simply waits in the chat.
 */
internal class AndroidAnswerNotices(
    private val application: Application,
    switches: NoticeSwitches = NoticeSwitches.ON,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : AnswerNotices {

    private val manager = NotificationManagerCompat.from(application)

    @Volatile
    private var running = false

    @Volatile
    private var resumed = 0

    @Volatile
    private var serviceOn = false

    /** The switch, followed for as long as the app runs; on until it is read. */
    @Volatile
    private var switchedOn = true

    init {
        scope.launch {
            switches.answersReady.collect { on ->
                switchedOn = on
                if (!on) stopService()
            }
        }
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    resumed++
                    stopService()
                }

                override fun onActivityPaused(activity: Activity) {
                    resumed = (resumed - 1).coerceAtLeast(0)
                    if (running && resumed == 0) startService()
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

                override fun onActivityStarted(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    override fun working() {
        running = true
    }

    override fun idle() {
        running = false
        stopService()
    }

    @Suppress("MissingPermission") // allowed() checks POST_NOTIFICATIONS first; posting can still be refused.
    override fun ready(conversationId: Long?, question: String, failed: Boolean) {
        if (!switchedOn || !allowed()) return
        createChannel(application)
        try {
            manager.notify(tag(conversationId), NOTIFICATION_ID, readyNotification(conversationId, question, failed))
        } catch (_: SecurityException) {
            // The permission went between the check and the post: the answer is waiting in the chat.
        }
    }

    override fun clear(conversationId: Long) {
        manager.cancel(tag(conversationId), NOTIFICATION_ID)
    }

    internal fun readyNotification(conversationId: Long?, question: String, failed: Boolean): Notification {
        val context = application
        val public = NotificationCompat.Builder(context, CHANNEL_ANSWERS)
            .setSmallIcon(DesignR.drawable.ic_valo_mark_monochrome)
            .setContentTitle(context.getString(R.string.answer_ready_public))
            .build()
        val title = context.getString(if (failed) R.string.answer_failed_title else R.string.answer_ready_title)
        val text = if (failed) context.getString(R.string.answer_failed_text) else question.take(MAX_QUESTION)
        return NotificationCompat.Builder(context, CHANNEL_ANSWERS)
            .setSmallIcon(DesignR.drawable.ic_valo_mark_monochrome)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openIntent(context, conversationId))
            .build()
    }

    private fun allowed(): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(application, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        return granted && manager.areNotificationsEnabled()
    }

    private fun startService() {
        if (serviceOn || !switchedOn) return
        serviceOn = AnswerService.start(application)
    }

    private fun stopService() {
        if (!serviceOn) return
        serviceOn = false
        AnswerService.stop(application)
    }

    companion object {
        const val CHANNEL_ANSWERS = "valo.answers_ready"

        /** Notifications are told apart by their tag, the conversation's id. */
        internal const val NOTIFICATION_ID = 1

        /** The question shown in the private version is cut to this many characters. */
        private const val MAX_QUESTION = 120

        internal fun tag(conversationId: Long?): String = "answer:${conversationId ?: "new"}"

        internal fun createChannel(context: Context) {
            NotificationManagerCompat.from(context).createNotificationChannel(
                NotificationChannelCompat.Builder(CHANNEL_ANSWERS, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(context.getString(R.string.answer_channel))
                    .setDescription(context.getString(R.string.answer_channel_description))
                    .build(),
            )
        }

        /** Opens Valo at the conversation (`valo://assistant/<id>`), or at the chat without one. */
        internal fun openIntent(context: Context, conversationId: Long?): PendingIntent {
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?: Intent().setPackage(context.packageName)
            launch.action = Intent.ACTION_VIEW
            launch.removeCategory(Intent.CATEGORY_LAUNCHER)
            launch.data = Uri.parse(conversationId?.let(AssistantThreadLink::address) ?: CHAT_ADDRESS)
            launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                context,
                (conversationId ?: 0L).hashCode(),
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private const val CHAT_ADDRESS = "valo://assistant"
    }
}
