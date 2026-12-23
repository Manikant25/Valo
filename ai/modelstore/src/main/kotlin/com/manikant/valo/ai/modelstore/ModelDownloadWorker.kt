package com.manikant.valo.ai.modelstore

import android.content.Context
import android.content.pm.ServiceInfo
import android.text.format.Formatter
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.File

/** Where release models live: `filesDir/models/`, internal storage, excluded from backups (#47). */
object ModelStorage {
    const val MODELS_DIR = "models"

    fun modelsDir(context: Context): File = File(context.filesDir, MODELS_DIR)
}

/**
 * Downloads one catalogue model ([ModelDownloader]) as a foreground data-sync job with a progress
 * notification and a Cancel action. Network failures are retried with WorkManager's backoff, and
 * each try resumes the partial file; a file that doesn't verify, a full disk or a blocked host
 * fails at once. Progress goes to WorkManager ([KEY_PHASE], [KEY_DOWNLOADED], [KEY_TOTAL]), which
 * [WorkManagerModelStore] turns into [ModelState].
 */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val model = ModelCatalog.byId(inputData.getString(KEY_MODEL)) ?: return Result.failure()
        val total = model.integrity.sizeBytes
        startForeground(model, downloaded = 0, total = total)
        val downloader = ModelDownloader(HttpsModelSource(), ModelStorage.modelsDir(applicationContext))
        val result = downloader.download(model) { progress ->
            when (progress) {
                is DownloadProgress.Downloading -> {
                    setProgress(progressData(PHASE_DOWNLOADING, progress.downloadedBytes, progress.totalBytes))
                    startForeground(model, progress.downloadedBytes, progress.totalBytes)
                }

                DownloadProgress.Verifying -> setProgress(progressData(PHASE_VERIFYING, total, total))
            }
        }
        return when (result) {
            is DownloadResult.Done -> Result.success()

            is DownloadResult.Failed -> {
                val failure = result.failure
                if (failure.retryable &&
                    runAttemptCount < MAX_ATTEMPTS
                ) {
                    Result.retry()
                } else {
                    Result.failure(output(failure))
                }
            }
        }
    }

    /**
     * Shows (or updates) the progress notification. Android 12+ refuses to start a foreground
     * service from the background; the download then runs as plain background work, which the
     * system may stop, and the next try resumes it.
     */
    private suspend fun startForeground(model: CatalogModel, downloaded: Long, total: Long) {
        try {
            setForeground(foregroundInfo(model, downloaded, total))
        } catch (_: IllegalStateException) {
            // Not allowed now; carry on without the notification.
        }
    }

    private fun foregroundInfo(model: CatalogModel, downloaded: Long, total: Long): ForegroundInfo {
        val context = applicationContext
        NotificationManagerCompat.from(context).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.model_download_channel))
                .build(),
        )
        val percent = if (total > 0) (downloaded * PERCENT / total).toInt() else 0
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(R.string.model_download_title))
            .setContentText(
                context.getString(
                    R.string.model_download_progress,
                    Formatter.formatShortFileSize(context, downloaded),
                    Formatter.formatShortFileSize(context, model.integrity.sizeBytes),
                ),
            )
            .setProgress(PERCENT, percent, downloaded == 0L)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(
                0,
                context.getString(R.string.model_download_cancel),
                WorkManager.getInstance(context).createCancelPendingIntent(id),
            )
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val UNIQUE_NAME = "valo-model-download"
        const val KEY_MODEL = "model"
        const val KEY_PHASE = "phase"
        const val KEY_DOWNLOADED = "downloaded"
        const val KEY_TOTAL = "total"
        const val KEY_FAILURE = "failure"
        const val KEY_NEEDED = "needed"
        const val PHASE_DOWNLOADING = "downloading"
        const val PHASE_VERIFYING = "verifying"

        /** Tries before a network or server failure is shown as failed. */
        const val MAX_ATTEMPTS = 8

        private const val CHANNEL_ID = "model_download"
        private const val NOTIFICATION_ID = 4601
        private const val PERCENT = 100

        private fun progressData(phase: String, downloaded: Long, total: Long): Data =
            workDataOf(KEY_PHASE to phase, KEY_DOWNLOADED to downloaded, KEY_TOTAL to total)

        internal fun output(failure: DownloadFailure): Data = workDataOf(
            KEY_FAILURE to failureKind(failure).name,
            KEY_NEEDED to ((failure as? DownloadFailure.NotEnoughSpace)?.neededBytes ?: 0L),
        )

        internal fun failureKind(failure: DownloadFailure): FailureKind = when (failure) {
            is DownloadFailure.NotEnoughSpace -> FailureKind.NotEnoughSpace
            is DownloadFailure.Network -> FailureKind.Network
            is DownloadFailure.Server -> FailureKind.Server
            DownloadFailure.Corrupt -> FailureKind.Corrupt
            is DownloadFailure.BlockedHost -> FailureKind.BlockedHost
        }
    }
}
