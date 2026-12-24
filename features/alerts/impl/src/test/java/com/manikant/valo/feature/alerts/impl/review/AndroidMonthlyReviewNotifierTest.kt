package com.manikant.valo.feature.alerts.impl.review

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.review.FactKind
import com.manikant.valo.domain.review.MonthlyReview
import com.manikant.valo.domain.review.ReviewFact
import com.manikant.valo.feature.alerts.api.AlertLaunch
import kotlinx.datetime.Month
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class AndroidMonthlyReviewNotifierTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val notifier = AndroidMonthlyReviewNotifier(context)
    private val review = MonthlyReview(
        month = DateRange.month(2026, Month.NOVEMBER),
        monthName = "November",
        previousMonthName = "October",
        facts = listOf(ReviewFact(FactKind.TOTAL, "Spent in November", "€880", "", sentence = "You spent €880.")),
    )

    @Before
    fun grant() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun `the review's notification names the month, no amount, and opens the review`() {
        notifier.post(review)

        val notification = shadowOf(manager).allNotifications.single()
        assertEquals(AndroidMonthlyReviewNotifier.CHANNEL_REVIEW, notification.channelId)
        assertEquals("Your November review is ready", notification.extras.getString(Notification.EXTRA_TITLE))
        val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertFalse(text, text.any(Char::isDigit))
        val opened = shadowOf(notification.contentIntent).savedIntent
        assertEquals("review:2026-11", opened.getStringExtra(AlertLaunch.EXTRA_ALERT_ID))
        assertEquals(
            NotificationManager.IMPORTANCE_DEFAULT,
            manager.getNotificationChannel(AndroidMonthlyReviewNotifier.CHANNEL_REVIEW).importance,
        )
    }

    @Test
    fun `nothing is posted without the permission`() {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier.post(review)
        assertTrue(shadowOf(manager).allNotifications.isEmpty())
    }
}
