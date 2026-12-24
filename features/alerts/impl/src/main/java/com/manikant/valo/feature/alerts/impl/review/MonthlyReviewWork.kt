package com.manikant.valo.feature.alerts.impl.review

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** Schedules [MonthlyReviewWorker] while the review's switch is on. */
interface MonthlyReviewScheduler {
    fun schedule()

    fun cancel()

    /** One extra check at [at]: when quiet hours end on a day the review is due. */
    fun runAt(at: Instant)
}

/**
 * [MonthlyReviewScheduler] on WorkManager: one unique daily job whose first run is the next 1st of
 * a month at [MonthlyReviewSchedule.HOUR]. A month has no fixed length, so the job runs daily and
 * [MonthlyReviewSchedule.dueMonth] decides; on other days a run reads one small file and stops.
 * It needs no network.
 */
class WorkManagerMonthlyReviewScheduler(private val context: Context, private val clock: Clock) :
    MonthlyReviewScheduler {

    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    override fun schedule() {
        val now = clock.now()
        val next = MonthlyReviewSchedule.nextRun(now, TimeZone.currentSystemDefault())
        val request = PeriodicWorkRequestBuilder<MonthlyReviewWorker>(1, TimeUnit.DAYS)
            .setInitialDelay((next - now).inWholeMinutes, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(MonthlyReviewWorker.UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun cancel() {
        workManager.cancelUniqueWork(MonthlyReviewWorker.UNIQUE_NAME)
        workManager.cancelUniqueWork(MonthlyReviewWorker.ONCE_NAME)
    }

    override fun runAt(at: Instant) {
        val delay = maxOf(0L, (at - clock.now()).inWholeMinutes)
        val request = OneTimeWorkRequestBuilder<MonthlyReviewWorker>().setInitialDelay(delay, TimeUnit.MINUTES).build()
        workManager.enqueueUniqueWork(MonthlyReviewWorker.ONCE_NAME, ExistingWorkPolicy.REPLACE, request)
    }
}

/** The daily run: posts the monthly review's notification when one is due. */
class MonthlyReviewWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params),
    KoinComponent {

    private val checker: MonthlyReviewChecker by inject()

    @Suppress("TooGenericExceptionCaught") // Background work never crashes the app; it tries again tomorrow.
    override suspend fun doWork(): Result = try {
        withTimeoutOrNull(RUN_LIMIT) { checker.check() }
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.success()
    }

    companion object {
        const val UNIQUE_NAME = "valo-monthly-review"

        /** The extra check when quiet hours end. */
        const val ONCE_NAME = "valo-monthly-review-after-quiet"

        /** Waiting for the stored ledger and composing the facts take seconds; never hold the job longer. */
        private val RUN_LIMIT = 3.minutes
    }
}
