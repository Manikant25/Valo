package com.manikant.valo.capture.notifications

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.provider.Telephony
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TransactionSource
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.time.Instant

/**
 * Bank and UPI app notifications, from the moment the user grants notification access. Android
 * keeps no notification history, so [backfill] is always empty; the notifications still on
 * screen when the listener connects are delivered through [live].
 *
 * [PaymentNotificationListener] (created by the system, not by Koin) hands each posted
 * notification to [onPosted]; only allow-listed apps get past it.
 */
class NotificationSource(private val context: Context, private val allowList: PaymentAppAllowList) :
    TransactionSource {

    private val messages = MutableSharedFlow<RawMessage>(
        replay = REPLAY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    override val sourceType: SourceType = SourceType.NOTIFICATION

    override fun live(): Flow<RawMessage> = messages.asSharedFlow()

    override fun backfill(newerThan: Instant?, olderThan: Instant?): Flow<RawMessage> = emptyFlow()

    override fun hasAccess(): Boolean = context.getSystemService(NotificationManager::class.java)
        ?.isNotificationListenerAccessGranted(ComponentName(context, PaymentNotificationListener::class.java)) == true

    /** Never blocks: called on the listener's main thread. */
    internal fun onPosted(notification: PostedNotification) {
        if (!isAllowed(notification.packageName)) return
        notification.toRawMessage()?.let { messages.tryEmit(it) }
    }

    /**
     * Cheap check before the listener copies any notification text. Runs for every notification
     * on the device, so the default SMS app is looked up only for allow-listed packages.
     */
    internal fun isAllowed(packageName: String): Boolean = packageName in allowList.packages &&
        allowList.isAllowed(packageName, Telephony.Sms.getDefaultSmsPackage(context))

    private companion object {
        /** Enough for a burst (a UPI payment and its bank alert) to reach a collector that starts late. */
        const val REPLAY = 32
    }
}
