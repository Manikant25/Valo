package com.manikant.valo.feature.assistant.impl.notify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.data.notify.NoticeSwitches
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class AndroidAnswerNoticesTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val notices = AndroidAnswerNotices(context)

    @Before
    fun grant() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun posted(): List<Notification> = shadowOf(manager).allNotifications

    @Test
    fun theLockScreenSeesOnlyThatAnAnswerIsReady() {
        val notification = notices.readyNotification(7, "How much did I spend on food?", failed = false)

        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        val public = notification.publicVersion
        assertEquals("Valo has your answer", public.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(null, public.extras.getCharSequence(Notification.EXTRA_TEXT))
        // The private version shows the question, never the answer.
        assertEquals("Valo has your answer", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(
            "How much did I spend on food?",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString(),
        )
    }

    @Test
    fun aFailedAnswerSaysSoKindly() {
        val notification = notices.readyNotification(7, "How much?", failed = true)
        assertEquals("I couldn't finish that answer", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Tap to ask again.", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test
    fun tappingOpensTheThreadInValo() {
        val notification = notices.readyNotification(7, "How much?", failed = false)
        val intent: Intent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("valo://assistant/7", intent.dataString)
        // Only Valo: the app's launcher activity (none in this library's tests, so its package).
        assertEquals(context.packageName, intent.component?.packageName ?: intent.`package`)
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
    }

    @Test
    fun oneNotificationPerThreadUpdatedNotStacked() {
        notices.ready(7, "First?", failed = false)
        notices.ready(7, "Second?", failed = false)
        notices.ready(8, "Other?", failed = false)
        assertEquals(2, posted().size)

        notices.clear(7)
        assertEquals(listOf("Other?"), posted().map { it.extras.getCharSequence(Notification.EXTRA_TEXT).toString() })
    }

    @Test
    fun itsOwnChannel() {
        notices.ready(7, "How much?", failed = false)
        val channel = manager.getNotificationChannel(AndroidAnswerNotices.CHANNEL_ANSWERS)
        assertEquals("Answers ready", channel.name)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
    }

    @Test
    fun withoutThePermissionNothingIsPostedAndNothingBreaks() {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notices.ready(7, "How much?", failed = false)
        assertTrue(posted().isEmpty())
    }

    @Test
    fun withAnswersReadyTurnedOffNothingIsPosted() {
        val switches = object : NoticeSwitches {
            override val backgroundReading = flowOf(true)
            override val answersReady = flowOf(false)
        }
        val off = AndroidAnswerNotices(context, switches, CoroutineScope(Dispatchers.Unconfined))
        off.ready(7, "How much?", failed = false)
        assertTrue(posted().isEmpty())
    }
}
