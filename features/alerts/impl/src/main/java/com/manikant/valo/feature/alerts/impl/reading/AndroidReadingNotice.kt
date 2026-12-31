package com.manikant.valo.feature.alerts.impl.reading

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.manikant.valo.core.data.llm.ReadingNotice
import com.manikant.valo.core.data.llm.ReadingProgress
import com.manikant.valo.feature.alerts.impl.R
import com.manikant.valo.core.designsystem.R as DesignR

/**
 * The ongoing notification while the model reads a backlog of messages in the background (#292):
 * low priority, silent, on its own channel ("Background reading"), with how many messages are
 * read of how many and a Pause button ([ReadingPauseReceiver]). Counts only: never an amount or a
 * merchant, so it is the same on the lock screen. Tapping it opens Valo.
 */
class AndroidReadingNotice(private val context: Context) : ReadingNotice {

    override fun notification(progress: ReadingProgress): Notification {
        NotificationManagerCompat.from(context).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_READING, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.reading_channel))
                .setDescription(context.getString(R.string.reading_channel_description))
                .setShowBadge(false)
                .build(),
        )
        return NotificationCompat.Builder(context, CHANNEL_READING)
            .setSmallIcon(DesignR.drawable.ic_valo_mark_monochrome)
            .setContentTitle(context.getString(R.string.reading_title))
            .setContentText(
                context.resources.getQuantityString(
                    R.plurals.reading_progress,
                    progress.total,
                    progress.done,
                    progress.total,
                ),
            )
            .setProgress(progress.total, progress.done, progress.total == 0)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(openIntent())
            .addAction(0, context.getString(R.string.reading_pause), pauseIntent())
            .build()
    }

    private fun openIntent(): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        return PendingIntent.getActivity(context, REQUEST_OPEN, launch, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun pauseIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_PAUSE,
        Intent(context, ReadingPauseReceiver::class.java).setAction(ReadingPauseReceiver.ACTION_PAUSE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val CHANNEL_READING = "valo.background_reading"
        private const val REQUEST_OPEN = 2920
        private const val REQUEST_PAUSE = 2921
    }
}
