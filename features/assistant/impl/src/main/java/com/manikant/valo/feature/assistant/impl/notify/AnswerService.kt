package com.manikant.valo.feature.assistant.impl.notify

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.manikant.valo.feature.assistant.impl.R
import com.manikant.valo.core.designsystem.R as DesignR

/**
 * Keeps Valo alive while a question the user left running finishes (#292): a `shortService`
 * foreground service with a quiet "finishing your answer" notification. [AndroidAnswerNotices]
 * starts it when Valo leaves the screen mid-answer and stops it when the answer ends or the user
 * comes back. Android gives a short service about three minutes; at the limit ([onTimeout]) it
 * stops, and the answer carries on as far as Android allows. Not exported.
 */
class AnswerService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every start must go foreground at once, even one that only stops it.
        val notification = NotificationCompat.Builder(this, AndroidAnswerNotices.CHANNEL_ANSWERS)
            .setSmallIcon(DesignR.drawable.ic_valo_mark_monochrome)
            .setContentTitle(getString(R.string.answer_working_title))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(AndroidAnswerNotices.openIntent(this, null))
            .build()
        AndroidAnswerNotices.createChannel(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        running = true
        // Stopped before it got here: it may end only now that it went foreground.
        if (!wanted) finish()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    /** The short service's time is up: stop now, as Android requires. */
    override fun onTimeout(startId: Int) = finish()

    override fun onTimeout(startId: Int, fgsType: Int) = finish()

    override fun onBind(intent: Intent): IBinder? = null

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    internal companion object {
        private const val NOTIFICATION_ID = 2922

        /** Whether the answer still wants it; read when it starts, so a quick stop isn't lost. */
        @Volatile
        private var wanted = false

        /** It went foreground and hasn't been destroyed: stopping it now is safe. */
        @Volatile
        private var running = false

        /** Starts it; false when Android refuses (Valo is already in the background). */
        fun start(context: Context): Boolean {
            wanted = true
            return try {
                ContextCompat.startForegroundService(context, Intent(context, AnswerService::class.java))
                true
            } catch (e: IllegalStateException) {
                // Android 12+ refuses a start from the background: the answer goes on without it.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e !is ForegroundServiceStartNotAllowedException) {
                    throw e
                }
                wanted = false
                false
            }
        }

        /**
         * Stops it. One that hasn't gone foreground yet stops itself as soon as it has
         * ([onStartCommand] reads [wanted]): ending before that would crash the app.
         */
        fun stop(context: Context) {
            wanted = false
            if (running) context.stopService(Intent(context, AnswerService::class.java))
        }
    }
}
