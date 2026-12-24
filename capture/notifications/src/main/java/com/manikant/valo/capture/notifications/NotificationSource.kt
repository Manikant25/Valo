package com.manikant.valo.capture.notifications

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.provider.Telephony
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TransactionSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Instant

/**
 * Bank and UPI app notifications, from the moment the user grants notification access. Android
 * keeps no notification history, so [backfill] is always empty; the notifications still on
 * screen when the listener connects are delivered through [live].
 *
 * [PaymentNotificationListener] (created by the system, not by Koin) hands each posted
 * notification to [onPosted]; only allow-listed apps, as the user's [NotificationAppChoice] leaves
 * them, get past it ([ChoiceGate]). Every posting app's package name, and nothing else, is noted
 * in the choice's `seen` list ([noteSeen]) for *Add another app*.
 */
class NotificationSource(
    private val context: Context,
    private val allowList: PaymentAppAllowList,
    private val store: NotificationAppStore,
    private val scope: CoroutineScope,
) : TransactionSource {

    private val messages = MutableSharedFlow<RawMessage>(
        replay = REPLAY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private val gate = ChoiceGate(allowList, ::defaultSmsPackage) { posted ->
        posted.toRawMessage()?.let { messages.tryEmit(it) }
    }

    /** Package names already noted this process, so each is written at most once. */
    private val noted: MutableSet<String> = ConcurrentHashMap.newKeySet()

    init {
        scope.launch { store.choice.collect(gate::onChoice) }
    }

    override val sourceType: SourceType = SourceType.NOTIFICATION

    override fun live(): Flow<RawMessage> = messages.asSharedFlow()

    override fun backfill(newerThan: Instant?, olderThan: Instant?): Flow<RawMessage> = emptyFlow()

    override fun hasAccess(): Boolean = context.getSystemService(NotificationManager::class.java)
        ?.isNotificationListenerAccessGranted(ComponentName(context, PaymentNotificationListener::class.java)) == true

    /** Never blocks: called on the listener's main thread. */
    internal fun onPosted(notification: PostedNotification) = gate.onPosted(notification)

    /** Cheap check before the listener copies any notification text. */
    internal fun isAllowed(packageName: String): Boolean = gate.mayCopy(packageName)

    /**
     * Notes that [packageName] posted a notification: its name only, for *Add another app*. Valo
     * itself and SMS apps are never noted. Never blocks: the write runs in [scope].
     */
    internal fun noteSeen(packageName: String) {
        val worthNoting = packageName != context.packageName &&
            noted.add(packageName) &&
            gate.choice?.seen?.contains(packageName) != true &&
            !allowList.isSmsApp(packageName, defaultSmsPackage())
        if (worthNoting) scope.launch { store.update { it.copy(seen = it.seen + packageName) } }
    }

    private fun defaultSmsPackage(): String? = Telephony.Sms.getDefaultSmsPackage(context)

    private companion object {
        /** Enough for a burst (a UPI payment and its bank alert) to reach a collector that starts late. */
        const val REPLAY = 32
    }
}
