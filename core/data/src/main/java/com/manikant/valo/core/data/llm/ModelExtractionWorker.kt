package com.manikant.valo.core.data.llm

import android.content.Context
import android.os.BatteryManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.model.SourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/**
 * Runs the on-device model over the messages no template read, newest first. Needs the battery
 * not low. Charging is preferred: unplugged it reads [UNPLUGGED_BATCH] messages and leaves the
 * rest for when the phone charges. Stopped by the system or cancelled, it is simply run again:
 * answers already given are stored, so nothing is asked twice.
 */
class ModelExtractionWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params),
    KoinComponent {

    private val repository: PipelineRepository by inject()
    private val scheduler: ModelWorkScheduler by inject()

    @Suppress("TooGenericExceptionCaught") // Background work never crashes the app; it tries again later.
    override suspend fun doWork(): Result {
        val request = ModelWorkRequest(
            sourceType = inputData.getString(KEY_SOURCE)?.let { name ->
                SourceType.entries.firstOrNull { it.name == name }
            },
            limit = inputData.getInt(KEY_LIMIT, NO_LIMIT).takeIf { it != NO_LIMIT },
        )
        return try {
            val outcome = repository.runModelWork(request, maxMessages = if (charging()) null else UNPLUGGED_BATCH)
            if (outcome == ModelRunOutcome.MoreLeft) scheduler.continueWhenCharging(request)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun charging(): Boolean =
        applicationContext.getSystemService(BatteryManager::class.java)?.isCharging ?: false

    companion object {
        const val UNIQUE_NAME = "valo-model-extraction"
        const val UNPLUGGED_BATCH = 25
        internal const val KEY_SOURCE = "source"
        internal const val KEY_LIMIT = "limit"
        internal const val NO_LIMIT = -1
    }
}

/** [ModelWorkScheduler] on WorkManager: one unique chain of [ModelExtractionWorker]s. */
class WorkManagerModelWorkScheduler(private val context: Context) : ModelWorkScheduler {

    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    override val state: Flow<ModelWorkState> = flow {
        emitAll(
            workManager.getWorkInfosForUniqueWorkFlow(ModelExtractionWorker.UNIQUE_NAME).map { infos ->
                when {
                    infos.any { it.state == WorkInfo.State.RUNNING } -> ModelWorkState.Running

                    infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED } ->
                        ModelWorkState.Waiting

                    else -> ModelWorkState.Idle
                }
            },
        )
    }

    override fun schedule(request: ModelWorkRequest, replace: Boolean) =
        enqueue(request, requiresCharging = false, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP)

    override fun continueWhenCharging(request: ModelWorkRequest) =
        enqueue(request, requiresCharging = true, ExistingWorkPolicy.APPEND_OR_REPLACE)

    override fun cancel() {
        workManager.cancelUniqueWork(ModelExtractionWorker.UNIQUE_NAME)
    }

    private fun enqueue(request: ModelWorkRequest, requiresCharging: Boolean, policy: ExistingWorkPolicy) {
        val work = OneTimeWorkRequestBuilder<ModelExtractionWorker>()
            .setConstraints(
                Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresCharging(requiresCharging).build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .setInputData(
                workDataOf(
                    ModelExtractionWorker.KEY_SOURCE to request.sourceType?.name,
                    ModelExtractionWorker.KEY_LIMIT to (request.limit ?: ModelExtractionWorker.NO_LIMIT),
                ),
            )
            .build()
        workManager.enqueueUniqueWork(ModelExtractionWorker.UNIQUE_NAME, policy, work)
    }

    private companion object {
        const val BACKOFF_SECONDS = 60L
    }
}
