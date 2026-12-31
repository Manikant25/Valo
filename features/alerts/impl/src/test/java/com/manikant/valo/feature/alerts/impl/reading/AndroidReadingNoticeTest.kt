package com.manikant.valo.feature.alerts.impl.reading

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.data.llm.ReadingProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class AndroidReadingNoticeTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val notice = AndroidReadingNotice(context)

    @Test
    fun aSilentOngoingNotificationWithCountsOnly() {
        val notification = notice.notification(ReadingProgress(done = 12, total = 40))
        val extras = notification.extras

        assertEquals("Valo is reading your new messages…", extras.getString(Notification.EXTRA_TITLE))
        assertEquals("12 of 40 messages", extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(40, extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(12, extras.getInt(Notification.EXTRA_PROGRESS))
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        // Only counts, so it may show in full on the lock screen.
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
    }

    @Test
    fun oneMessageReadsInTheSingular() {
        val text = notice.notification(
            ReadingProgress(done = 0, total = 1),
        ).extras.getCharSequence(Notification.EXTRA_TEXT)
        assertEquals("0 of 1 message", text.toString())
    }

    @Test
    fun itsOwnLowImportanceChannel() {
        notice.notification(ReadingProgress(1, 2))
        val channel = context.getSystemService(NotificationManager::class.java)
            .getNotificationChannel(AndroidReadingNotice.CHANNEL_READING)
        assertEquals("Background reading", channel.name)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
    }

    @Test
    fun pauseGoesToTheReceiver() {
        val notification = notice.notification(ReadingProgress(1, 2))
        val pause = notification.actions.single()
        assertEquals("Pause", pause.title.toString())
        val sent = shadowOf(pause.actionIntent).savedIntent
        assertEquals(ReadingPauseReceiver.ACTION_PAUSE, sent.action)
        assertEquals(ReadingPauseReceiver::class.java.name, sent.component?.className)
        assertTrue(shadowOf(pause.actionIntent).isBroadcast)
    }
}
