package com.manikant.valo.feature.alerts.impl.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.manikant.valo.feature.alerts.impl.store.AlertsState
import com.manikant.valo.feature.alerts.impl.store.AlertsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.time.Clock

/**
 * The buttons on an alert's notification (APP_SPEC W-04): *Snooze today* on a pace alert,
 * *Remind tomorrow* on a due reminder. Each changes the alerts store and takes the notification
 * away; the alert itself stays in the inbox. Not exported: only Valo's own notifications send it.
 */
class AlertActionReceiver :
    BroadcastReceiver(),
    KoinComponent {

    private val store: AlertsStore by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val alertId = intent.getStringExtra(EXTRA_ALERT_ID) ?: return
        val action = intent.action ?: return
        val pending = goAsync()
        scope.launch {
            try {
                store.update { apply(action, alertId, Clock.System.todayIn(TimeZone.currentSystemDefault()), it) }
                NotificationManagerCompat.from(context).cancel(alertId, AndroidAlertNotifier.NOTIFICATION_ID)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_SNOOZE_TODAY = "com.manikant.valo.alerts.SNOOZE_TODAY"
        const val ACTION_REMIND_TOMORROW = "com.manikant.valo.alerts.REMIND_TOMORROW"
        const val EXTRA_ALERT_ID = "com.manikant.valo.alerts.ALERT_ID"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /**
         * What [action] does to the stored state on [today]. Snoozing marks the alert read and
         * quiets pace notifications for the day; reminding tomorrow lets the alert be considered
         * again from the next day.
         */
        fun apply(action: String, alertId: String, today: LocalDate, state: AlertsState): AlertsState = when (action) {
            ACTION_SNOOZE_TODAY -> state.copy(
                paceSnoozedOn = today.toString(),
                read = if (alertId in state.read) state.read else state.read + alertId,
            )

            ACTION_REMIND_TOMORROW -> state.copy(
                remindOn = state.remindOn + (alertId to today.plus(1, DateTimeUnit.DAY).toString()),
                seen = state.seen - alertId,
            )

            else -> state
        }
    }
}
