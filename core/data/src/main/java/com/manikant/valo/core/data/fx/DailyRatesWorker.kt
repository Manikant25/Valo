package com.manikant.valo.core.data.fx

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/**
 * [RateDownloadScheduler] on WorkManager: one unique daily job that needs a network. Scheduling
 * again keeps the job that is there, so following the switch at every start doesn't move it; the
 * first run comes as soon as there is a network.
 */
class WorkManagerRateScheduler(private val context: Context) : RateDownloadScheduler {

    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    override fun schedule() {
        val request = PeriodicWorkRequestBuilder<DailyRatesWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        workManager.enqueueUniquePeriodicWork(DailyRatesWorker.UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun cancel() {
        workManager.cancelUniqueWork(DailyRatesWorker.UNIQUE_NAME)
    }
}

/** The daily run: downloads the rate file; a failed download is tried again later the same day. */
class DailyRatesWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params),
    KoinComponent {

    private val rates: DailyRates by inject()

    override suspend fun doWork(): Result =
        if (rates.download() || runAttemptCount >= MAX_ATTEMPTS) Result.success() else Result.retry()

    companion object {
        const val UNIQUE_NAME = "valo-daily-rates"
        private const val MAX_ATTEMPTS = 3
    }
}
