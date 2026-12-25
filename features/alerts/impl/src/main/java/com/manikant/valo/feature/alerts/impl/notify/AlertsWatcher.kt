package com.manikant.valo.feature.alerts.impl.notify

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.feature.alerts.impl.engine.AlertKind
import com.manikant.valo.feature.alerts.impl.review.MonthlyReviewScheduler
import com.manikant.valo.feature.alerts.impl.store.AlertsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Starts alert checks for the life of the process: `:app` calls [start] once. Live messages reach
 * the pipeline whenever the process runs (the notification listener and the SMS receiver keep
 * it alive), so scams and pace are checked as each change to the pipeline settles. Dues and
 * refunds wait for the morning's [AlertsWorker], scheduled while either is turned on; the monthly
 * review waits for its own job ([reviewScheduler]), scheduled while its switch is on.
 */
class AlertsWatcher(
    private val pipeline: PipelineRepository,
    private val store: AlertsStore,
    private val checker: AlertsChecker,
    private val scheduler: DailyCheckScheduler,
    private val scope: CoroutineScope,
    private val reviewScheduler: MonthlyReviewScheduler? = null,
) {
    private var started = false

    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        scope.launch {
            store.state.map { it.settings.needsDailyCheck }.distinctUntilChanged().collect { needed ->
                if (needed) scheduler.schedule() else scheduler.cancel()
            }
        }
        reviewScheduler?.let { review ->
            scope.launch {
                store.state.map { it.settings.monthlyReview }.distinctUntilChanged().collect { on ->
                    if (on) review.schedule() else review.cancel()
                }
            }
        }
        scope.launch {
            pipeline.state.debounce(SETTLE).collect { checker.check(it, LIVE_KINDS) }
        }
    }

    private companion object {
        /** Let a burst of changes (a message, then its rebuild) settle before checking. */
        val SETTLE = 1.seconds
        val LIVE_KINDS = setOf(AlertKind.SCAM, AlertKind.PACE)
    }
}

/** Schedules [AlertsWorker] once a day. */
interface DailyCheckScheduler {
    fun schedule()

    fun cancel()
}

/** [DailyCheckScheduler] on WorkManager: one unique periodic job, first run at the next [MORNING_HOUR]. */
class WorkManagerDailyCheckScheduler(private val context: Context, private val clock: Clock) : DailyCheckScheduler {

    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    override fun schedule() {
        val zone = TimeZone.currentSystemDefault()
        val now = clock.now()
        val today = now.toLocalDateTime(zone).date
        val morning = LocalTime(MORNING_HOUR, 0)
        val todayMorning = today.atTime(morning).toInstant(zone)
        val next = if (todayMorning >
            now
        ) {
            todayMorning
        } else {
            today.plus(1, DateTimeUnit.DAY).atTime(morning).toInstant(zone)
        }
        val request = PeriodicWorkRequestBuilder<AlertsWorker>(1, TimeUnit.DAYS)
            .setInitialDelay((next - now).inWholeMinutes, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(AlertsWorker.UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun cancel() {
        workManager.cancelUniqueWork(AlertsWorker.UNIQUE_NAME)
    }

    private companion object {
        /** Due reminders arrive in the morning (APP_SPEC §9: 9 am). */
        const val MORNING_HOUR = 9
    }
}

/**
 * The morning check: waits for the pipeline to restore the stored ledger, then checks every kind
 * of alert (dues and refunds are only checked here).
 */
class AlertsWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params),
    KoinComponent {

    private val pipeline: PipelineRepository by inject()
    private val checker: AlertsChecker by inject()

    @Suppress("TooGenericExceptionCaught") // Background work never crashes the app; it tries again tomorrow.
    override suspend fun doWork(): Result = try {
        val restored = withTimeoutOrNull(RESTORE_WAIT) {
            pipeline.state.first { it.activity?.kind != ActivityKind.RESTORING }
        }
        if (restored != null) checker.check(restored, AlertKind.entries.toSet())
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.success()
    }

    companion object {
        const val UNIQUE_NAME = "valo-alerts-daily"
        private val RESTORE_WAIT = 2.minutes
    }
}
