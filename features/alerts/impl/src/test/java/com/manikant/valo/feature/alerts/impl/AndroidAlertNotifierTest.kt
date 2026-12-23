package com.manikant.valo.feature.alerts.impl

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.feature.alerts.api.AlertLaunch
import com.manikant.valo.feature.alerts.impl.notify.AndroidAlertNotifier
import com.manikant.valo.feature.alerts.impl.store.AlertSettings
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class AndroidAlertNotifierTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val notifier = AndroidAlertNotifier(context) { NumberingStyle.International }

    @Before
    fun grant() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun posted(): List<Notification> = shadowOf(manager).allNotifications

    @Test
    fun `amounts stay off the lock screen by default`() = runTest {
        notifier.post(AlertsPreviewData.due, AlertSettings(dues = true))

        val notification = posted().single()
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertEquals("Valo has an update", notification.publicVersion.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Example Card is due in 2 days", notification.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("€420"))
        assertEquals(AndroidAlertNotifier.CHANNEL_DUES, notification.channelId)
    }

    @Test
    fun `amounts show on the lock screen once the user allows it`() = runTest {
        notifier.post(AlertsPreviewData.pace, AlertSettings(pace = true, amountsOnLockScreen = true))

        assertEquals(Notification.VISIBILITY_PUBLIC, posted().single().visibility)
    }

    @Test
    fun `a scam warning goes to the urgent channel and opens its warning`() = runTest {
        notifier.post(AlertsPreviewData.scam, AlertSettings(scams = true))

        val notification = posted().single()
        assertEquals(AndroidAlertNotifier.CHANNEL_SCAMS, notification.channelId)
        assertEquals(
            NotificationManager.IMPORTANCE_HIGH,
            manager.getNotificationChannel(AndroidAlertNotifier.CHANNEL_SCAMS).importance,
        )
        val opened = shadowOf(notification.contentIntent).savedIntent
        assertEquals("scam:m1", opened.getStringExtra(AlertLaunch.EXTRA_ALERT_ID))
    }

    @Test
    fun `nothing is posted without the permission`() = runTest {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        assertFalse(notifier.canNotify())
        notifier.post(AlertsPreviewData.scam, AlertSettings(scams = true))
        assertTrue(posted().isEmpty())
    }
}
