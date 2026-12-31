package com.manikant.valo.feature.alerts.impl.store

import com.manikant.valo.feature.alerts.impl.engine.AlertKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * Which alerts may post a notification (APP_SPEC §9), each off until the user turns it on, and
 * whether amounts may show on the lock screen (off: the lock screen shows "Valo has an update").
 * Quiet hours (APP_SPEC §4 O-11: 10 pm to 8 am by default) hold every alert but a scam warning
 * until they end. Times are minutes after midnight, on the phone's clock.
 */
@Serializable
data class AlertSettings(
    val pace: Boolean = false,
    val dues: Boolean = false,
    val refunds: Boolean = false,
    val scams: Boolean = false,
    val amountsOnLockScreen: Boolean = false,
    val quietHours: Boolean = true,
    val quietFrom: Int = DEFAULT_QUIET_FROM,
    val quietUntil: Int = DEFAULT_QUIET_UNTIL,
    /** The monthly review's notification on the 1st (H-04). */
    val monthlyReview: Boolean = false,
    /** The ongoing notification while Valo reads new messages in the background (#292); starts on. */
    val backgroundReading: Boolean = true,
    /** "Valo has your answer" for a question left running (#292); starts on. */
    val answersReady: Boolean = true,
) {
    /** Whether [minuteOfDay] falls in quiet hours; a window may run past midnight. */
    fun isQuiet(minuteOfDay: Int): Boolean = when {
        !quietHours || quietFrom == quietUntil -> false
        quietFrom < quietUntil -> minuteOfDay in quietFrom until quietUntil
        else -> minuteOfDay >= quietFrom || minuteOfDay < quietUntil
    }

    fun notifies(kind: AlertKind): Boolean = when (kind) {
        AlertKind.PACE -> pace
        AlertKind.DUE -> dues
        AlertKind.REFUND -> refunds
        AlertKind.SCAM -> scams
    }

    fun with(kind: AlertKind, on: Boolean): AlertSettings = when (kind) {
        AlertKind.PACE -> copy(pace = on)
        AlertKind.DUE -> copy(dues = on)
        AlertKind.REFUND -> copy(refunds = on)
        AlertKind.SCAM -> copy(scams = on)
    }

    /** Any alert that waits for the daily check (dues and refunds) is on. */
    val needsDailyCheck: Boolean get() = dues || refunds

    companion object {
        const val DEFAULT_QUIET_FROM = 22 * 60
        const val DEFAULT_QUIET_UNTIL = 8 * 60
    }
}

/**
 * The little the inbox keeps between runs: the settings, alert ids (read, dismissed, already
 * considered for a notification), the scam records (never message text) and today's count of
 * non-urgent notifications for the daily cap. No amounts: those stay in the encrypted ledger, and
 * the alerts are worked out from it again each time.
 */
@Serializable
data class AlertsState(
    val settings: AlertSettings = AlertSettings(),
    val read: List<String> = emptyList(),
    val dismissed: List<String> = emptyList(),
    /** Alerts already considered for a notification: each notifies at most once. */
    val seen: List<String> = emptyList(),
    val scams: List<ScamRecord> = emptyList(),
    /** The day (ISO) [sentToday] counts for. */
    val sentOn: String? = null,
    val sentToday: Int = 0,
    /** Alert id → the day (ISO) it may notify again: a due reminder the user asked to see tomorrow. */
    val remindOn: Map<String, String> = emptyMap(),
    /** The day (ISO) the user snoozed pace notifications for ("Snooze today"). */
    val paceSnoozedOn: String? = null,
    /** The last month (ISO, `2026-11`) the monthly review was considered for a notification. */
    val reviewNotifiedFor: String? = null,
) {
    /** The lists cut to their newest entries, so the file stays small. */
    fun trimmed(): AlertsState = copy(
        read = read.takeLast(MAX_IDS),
        dismissed = dismissed.takeLast(MAX_IDS),
        seen = seen.takeLast(MAX_IDS),
        scams = scams.sortedBy { it.receivedAtMillis }.takeLast(MAX_SCAMS),
        remindOn = remindOn.entries.toList().takeLast(MAX_IDS).associate { it.key to it.value },
    )

    companion object {
        const val MAX_IDS = 500
        const val MAX_SCAMS = 200
    }
}

/** Where [AlertsState] lives. */
interface AlertsStore {
    /** The stored state, then every change. */
    val state: Flow<AlertsState>

    /** Changes the state under a lock and stores it; returns the new state. */
    suspend fun update(change: (AlertsState) -> AlertsState): AlertsState
}

/** [AlertsStore] in memory, for tests and previews. */
class InMemoryAlertsStore(initial: AlertsState = AlertsState()) : AlertsStore {
    private val mutable = MutableStateFlow(initial)
    private val lock = Mutex()
    override val state: Flow<AlertsState> = mutable

    override suspend fun update(change: (AlertsState) -> AlertsState): AlertsState =
        lock.withLock { change(mutable.value).trimmed().also { mutable.value = it } }
}

/**
 * [AlertsStore] in one small JSON file, read on first use and written whole (through a temporary
 * file) after every change. A file that can't be read starts the state afresh.
 */
class FileAlertsStore(private val file: () -> File, private val ioDispatcher: CoroutineDispatcher) : AlertsStore {

    private val lock = Mutex()
    private var cache: MutableStateFlow<AlertsState>? = null

    override val state: Flow<AlertsState> = flow { emitAll(loaded()) }

    override suspend fun update(change: (AlertsState) -> AlertsState): AlertsState {
        val flow = loaded()
        return lock.withLock {
            val next = change(flow.value).trimmed()
            if (next != flow.value) {
                write(next)
                flow.value = next
            }
            next
        }
    }

    private suspend fun loaded(): MutableStateFlow<AlertsState> = lock.withLock {
        cache ?: MutableStateFlow(read()).also { cache = it }
    }

    private suspend fun read(): AlertsState = withContext(ioDispatcher) {
        val target = file()
        try {
            if (target.exists()) JSON.decodeFromString<AlertsState>(target.readText()) else AlertsState()
        } catch (_: IOException) {
            AlertsState()
        } catch (_: SerializationException) {
            AlertsState()
        } catch (_: IllegalArgumentException) {
            AlertsState()
        }
    }

    private suspend fun write(state: AlertsState) = withContext(ioDispatcher) {
        val target = file()
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, "${target.name}.tmp")
        temporary.writeText(JSON.encodeToString(AlertsState.serializer(), state))
        if (!temporary.renameTo(target)) {
            target.delete()
            temporary.renameTo(target)
        }
    }

    private companion object {
        val JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }
    }
}
