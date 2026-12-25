package com.manikant.valo.feature.alerts.impl.review

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.manikant.valo.domain.review.MonthlyReview
import com.manikant.valo.feature.alerts.api.AlertLaunch
import com.manikant.valo.feature.alerts.impl.R
import com.manikant.valo.feature.alerts.impl.notify.notificationsAllowed
import com.manikant.valo.feature.alerts.impl.store.AlertsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import com.manikant.valo.core.designsystem.R as DesignR

/** Posts the monthly review's notification. */
interface MonthlyReviewNotifier {
    /** Whether the system lets Valo post notifications at all. */
    fun canNotify(): Boolean

    fun post(review: MonthlyReview)
}

/** The facts of the month just ended, or `null` when they shouldn't notify now. */
fun interface ReviewFactsSource {
    suspend fun facts(): MonthlyReview?
}

/**
 * Decides whether the monthly review notifies now ([MonthlyReviewSchedule]): only while its switch
 * in Alerts settings is on, once per month, and only for a month with something recorded. The
 * facts come from [facts]; `null` means not now (a generator persona is loaded). During quiet
 * hours it waits: [scheduler] runs the check again when they end.
 */
class MonthlyReviewChecker(
    private val store: AlertsStore,
    private val notifier: MonthlyReviewNotifier,
    private val facts: ReviewFactsSource,
    private val clock: Clock,
    private val scheduler: MonthlyReviewScheduler? = null,
    private val zone: () -> TimeZone = TimeZone::currentSystemDefault,
) {
    private val lock = Mutex()

    suspend fun check() = lock.withLock {
        val state = store.state.first()
        if (!state.settings.monthlyReview || !notifier.canNotify()) return@withLock
        val now = clock.now()
        val zone = zone()
        val month = MonthlyReviewSchedule.dueMonth(now, zone, state.reviewNotifiedFor) ?: return@withLock
        val local = now.toLocalDateTime(zone)
        if (state.settings.isQuiet(local.hour * MINUTES_PER_HOUR + local.minute)) {
            scheduler?.runAt(MonthlyReviewSchedule.quietEnd(now, zone, state.settings.quietUntil))
            return@withLock
        }
        val review = facts.facts() ?: return@withLock
        if (review.month.start != month) return@withLock
        if (!review.isEmpty) notifier.post(review)
        store.update { it.copy(reviewNotifiedFor = MonthlyReviewSchedule.isoMonth(month)) }
    }

    private companion object {
        const val MINUTES_PER_HOUR = 60
    }
}

/**
 * The review's notification on its own channel. It carries no amount, only the month ("Your
 * November review is ready"), so the lock screen shows it as it is. Tapping it opens the review
 * ([AlertLaunch.REVIEW_PREFIX]).
 */
class AndroidMonthlyReviewNotifier(private val context: Context) : MonthlyReviewNotifier {

    private val manager = NotificationManagerCompat.from(context)

    override fun canNotify(): Boolean = notificationsAllowed(context)

    @Suppress("MissingPermission") // canNotify() checks POST_NOTIFICATIONS first; posting can still be refused.
    override fun post(review: MonthlyReview) {
        if (!canNotify()) return
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_REVIEW, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.alert_channel_review))
                .build(),
        )
        val id = AlertLaunch.REVIEW_PREFIX + MonthlyReviewSchedule.isoMonth(review.month.start)
        val notification = NotificationCompat.Builder(context, CHANNEL_REVIEW)
            .setSmallIcon(DesignR.drawable.ic_valo_mark_monochrome)
            .setContentTitle(context.getString(R.string.review_notification_title, review.monthName))
            .setContentText(context.getString(R.string.review_notification_body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openIntent(id))
            .build()
        try {
            manager.notify(id, NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // The permission was taken away between the check and the post.
        }
    }

    private fun openIntent(id: String): PendingIntent {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
        launch.putExtra(AlertLaunch.EXTRA_ALERT_ID, id)
        launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            id.hashCode(),
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_REVIEW = "valo.review"
        private const val NOTIFICATION_ID = 2
    }
}
