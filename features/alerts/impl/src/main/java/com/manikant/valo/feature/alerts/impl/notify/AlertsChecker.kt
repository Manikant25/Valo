package com.manikant.valo.feature.alerts.impl.notify

import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.feature.alerts.impl.engine.Alert
import com.manikant.valo.feature.alerts.impl.engine.AlertKind
import com.manikant.valo.feature.alerts.impl.engine.AlertsEngine
import com.manikant.valo.feature.alerts.impl.engine.PaceAlert
import com.manikant.valo.feature.alerts.impl.engine.ScamAlert
import com.manikant.valo.feature.alerts.impl.engine.isIn
import com.manikant.valo.feature.alerts.impl.store.AlertSettings
import com.manikant.valo.feature.alerts.impl.store.AlertsState
import com.manikant.valo.feature.alerts.impl.store.AlertsStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** Posts one alert's notification. */
interface AlertNotifier {
    /** Whether the system lets Valo post notifications at all (the Android 13+ permission, the app's switch). */
    fun canNotify(): Boolean

    suspend fun post(alert: Alert, settings: AlertSettings)
}

/**
 * Decides which alerts notify (APP_SPEC §9), for the [kinds] a caller checks: the live watcher
 * checks scams and pace as messages arrive, the daily work checks dues and refunds in the morning.
 *
 * - First, live scam messages are kept as [com.manikant.valo.feature.alerts.impl.store.ScamRecord]s,
 *   so the inbox lists them after a restart, whatever the settings.
 * - Each alert is considered once (its id goes into `seen`): it notifies only if its kind is
 *   turned on, it is still fresh (a pace alert today, a scam from the last day) and the user
 *   hasn't dismissed it. Alerts considered while their kind was off never notify later.
 * - At most [DAILY_CAP] non-urgent notifications a day; past it, alerts go to the inbox only.
 *   Scam warnings ignore the cap.
 * - During quiet hours only scam warnings are considered; every other alert is left for the
 *   first check after them (the watcher's on the next live message, the morning work's for dues).
 * - "Remind tomorrow" leaves a due reminder out until that day; "Snooze today" keeps pace alerts
 *   in the inbox only for the rest of the day.
 * - Nothing notifies while the ledger is being restored or a generator persona is loaded.
 */
class AlertsChecker(private val store: AlertsStore, private val notifier: AlertNotifier, private val clock: Clock) {
    private val engine = AlertsEngine()
    private val lock = Mutex()

    suspend fun check(state: PipelineState, kinds: Set<AlertKind>) = lock.withLock {
        if (state.activity?.kind == ActivityKind.RESTORING || state.fixture != null) return@withLock
        val stored = keepLiveScams(state)
        val now = clock.now()
        val local = now.toLocalDateTime(state.ledger.snapshot.zone)
        val today = local.date
        val quiet = stored.settings.isQuiet(local.hour * MINUTES_PER_HOUR + local.minute)
        val candidates = engine.alerts(state.ledger, today, stored.scams)
            .filter { it.kind in kinds && it.isDueFor(stored, today, quiet) }
            .sortedBy { it.at }
        if (candidates.isEmpty()) return@withLock

        var sentToday = if (stored.sentOn == today.toString()) stored.sentToday else 0
        val allowed = notifier.canNotify()
        candidates.filter { allowed && it.mayNotify(stored, now, today) }.forEach { alert ->
            val urgent = alert.kind == AlertKind.SCAM
            if (urgent || sentToday < DAILY_CAP) {
                notifier.post(alert, stored.settings)
                if (!urgent) sentToday++
            }
        }
        store.update { current ->
            current.copy(
                seen = current.seen + candidates.map { it.id }.filter { it !in current.seen },
                sentOn = today.toString(),
                sentToday = sentToday,
                remindOn = current.remindOn - candidates.map { it.id }.toSet(),
            )
        }
    }

    /** Keeps the live scam messages not seen before, so the inbox lists them after a restart. */
    private suspend fun keepLiveScams(state: PipelineState): AlertsState {
        val live = AlertsEngine.liveScams(state.messages)
        return store.update { current ->
            val known = current.scams.map { it.id }.toSet()
            val fresh = live.filter { it.id !in known && it.id !in current.dismissed }
            if (fresh.isEmpty()) current else current.copy(scams = current.scams + fresh)
        }
    }

    /**
     * Whether this check considers the alert: not considered before, dismissed or put off until a
     * later day, and outside quiet hours unless it is a scam warning.
     */
    private fun Alert.isDueFor(stored: AlertsState, today: LocalDate, quiet: Boolean): Boolean {
        val putOff = stored.remindOn[id]?.let { it > today.toString() } ?: false
        return !isIn(stored.seen) && !isIn(stored.dismissed) && !putOff && (!quiet || kind == AlertKind.SCAM)
    }

    /** Its kind is on, it is still fresh, and pace alerts aren't snoozed for today. */
    private fun Alert.mayNotify(stored: AlertsState, now: Instant, today: LocalDate): Boolean {
        val snoozed = kind == AlertKind.PACE && stored.paceSnoozedOn == today.toString()
        return stored.settings.notifies(kind) && isFresh(now, today) && !snoozed
    }

    /** A scam from the last day, a pace alert of today; dues and refunds stay current while they last. */
    private fun Alert.isFresh(now: Instant, today: LocalDate): Boolean = when (this) {
        is ScamAlert -> now - at < 1.days
        is PaceAlert -> day == today
        else -> true
    }

    companion object {
        /** Non-urgent notifications a day (APP_SPEC §9). */
        const val DAILY_CAP = 3

        private const val MINUTES_PER_HOUR = 60
    }
}
