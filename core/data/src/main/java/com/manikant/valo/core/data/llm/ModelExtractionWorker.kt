package com.manikant.valo.core.data.llm

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.manikant.valo.core.data.notify.NoticeSwitches
import com.manikant.valo.core.data.pipeline.ModelQueue
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.model.SourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/**
 * Runs the on-device model over the messages no template read, newest first. Needs the battery
 * not low. Charging is preferred: unplugged it reads [UNPLUGGED_BATCH] messages and leaves the
 * rest for when the phone charges. Stopped by the system or cancelled, it is simply run again:
 * answers already given are stored, so nothing is asked twice.
 *
 * While the model has messages to read, the run is a foreground service with an ongoing
 * notification ([ReadingNotice], #292): Android then keeps the app alive, and the model's
 * process with it, since it is bound `BIND_IMPORTANT` (#287). Android 12+ only allows that while
 * Valo is in the foreground, so a run started in the background (on the charger) stays plain
 * background work. Android 15+ gives `dataSync` services 6 hours a day; at the limit WorkManager
 * stops the run, and the next one carries on from the stored answers. The user can turn the
 * notification off ([NoticeSwitches.backgroundReading]); the run is then plain background work.
 */
class ModelExtractionWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params),
    KoinComponent {

    private val repository: PipelineRepository by inject()
    private val scheduler: ModelWorkScheduler by inject()

    /** Absent in builds without the app's notifications: the run is then plain background work. */
    private val notice: ReadingNotice? by lazy { getKoin().getOrNull<ReadingNotice>() }

    /** The user's switch for the notification, in Alerts' settings; on when there is none. */
    private val switches: NoticeSwitches by lazy { getKoin().getOrNull<NoticeSwitches>() ?: NoticeSwitches.ON }

    @Suppress("TooGenericExceptionCaught") // Background work never crashes the app; it tries again later.
    override suspend fun doWork(): Result {
        val request = ModelWorkRequest(
            sourceType = inputData.getString(KEY_SOURCE)?.let { name ->
                SourceType.entries.firstOrNull { it.name == name }
            },
            limit = inputData.getInt(KEY_LIMIT, NO_LIMIT).takeIf { it != NO_LIMIT },
        )
        val maxMessages = if (charging()) null else UNPLUGGED_BATCH
        return try {
            val outcome = coroutineScope {
                val shown = launch { showProgress(maxMessages) }
                try {
                    repository.runModelWork(request, maxMessages)
                } finally {
                    shown.cancel()
                }
            }
            if (outcome == ModelRunOutcome.MoreLeft) scheduler.continueWhenCharging(request)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }

    /**
     * Keeps the notification up to date while the model reads. The first update makes the run a
     * foreground service; when Android refuses that (Valo is in the background), it stops trying
     * and the run carries on without it. With its switch off, the run stays plain background work.
     */
    private suspend fun showProgress(maxMessages: Int?) {
        val notice = notice ?: return
        if (!switches.backgroundReading.first()) return
        val counter = ReadingCounter(maxMessages)
        var allowed = true
        repository.state
            .map { counter.progress(it.modelQueue) }
            .filterNotNull()
            .distinctUntilChanged()
            .takeWhile { allowed }
            .collect { progress ->
                try {
                    val notification = notice.notification(progress)
                    setForeground(
                        ForegroundInfo(
                            READING_NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                        ),
                    )
                } catch (_: IllegalStateException) {
                    // ForegroundServiceStartNotAllowedException: not while Valo is in the background.
                    allowed = false
                }
            }
    }

    private fun charging(): Boolean =
        applicationContext.getSystemService(BatteryManager::class.java)?.isCharging ?: false

    companion object {
        const val UNIQUE_NAME = "valo-model-extraction"
        const val UNPLUGGED_BATCH = 25

        /** The background-reading notification's id while the run is a foreground service (#292). */
        const val READING_NOTIFICATION_ID = 292
        internal const val KEY_SOURCE = "source"
        internal const val KEY_LIMIT = "limit"
        internal const val NO_LIMIT = -1
    }
}

/**
 * Turns the pipeline's [ModelQueue] into a run's progress (#292): messages read since the run
 * began, of those plus the ones still waiting; at most [maxMessages] when the run stops there.
 *
 * The pipeline counts a message as read a moment before it leaves the waiting list, so for that
 * moment "read + waiting" is one too many. The total therefore only grows when two updates in a
 * row agree on more: that brief +1 is gone by the next update, while a message that really
 * arrived stays. It never shrinks within a run, and never falls below what was read.
 */
internal class ReadingCounter(private val maxMessages: Int?) {
    private var start: Int? = null
    private var previous: Int? = null
    private var total = 0

    /** The progress to show, or `null` while the model has nothing to read. */
    fun progress(queue: ModelQueue): ReadingProgress? {
        val started = start
        if (!queue.running || (started == null && queue.waiting == 0)) return null
        val done = queue.read - (started ?: queue.read.also { start = it })
        val seen = done + queue.waiting
        val agreed = previous?.let { minOf(it, seen) } ?: seen
        previous = seen
        total = maxOf(total, agreed, done)
        val shown = maxMessages?.let { minOf(it, total) } ?: total
        return ReadingProgress(done = minOf(done, shown), total = shown)
    }
}

/**
 * [ModelWorkScheduler] on WorkManager: one unique chain of [ModelExtractionWorker]s. The pause and
 * the work to carry on with are kept in shared preferences, so a pause holds across restarts and [resume]
 * knows what to read again.
 */
class WorkManagerModelWorkScheduler(private val context: Context) : ModelWorkScheduler {

    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    private fun preferences(): SharedPreferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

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

    override fun schedule(request: ModelWorkRequest, replace: Boolean) {
        if (remember(request)) return
        enqueue(request, requiresCharging = false, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP)
    }

    override fun continueWhenCharging(request: ModelWorkRequest) {
        if (remember(request)) return
        enqueue(request, requiresCharging = true, ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    override fun cancel() {
        preferences().edit().clear().apply()
        workManager.cancelUniqueWork(ModelExtractionWorker.UNIQUE_NAME)
    }

    override fun pause() {
        preferences().edit().putBoolean(KEY_PAUSED, true).apply()
        workManager.cancelUniqueWork(ModelExtractionWorker.UNIQUE_NAME)
    }

    override fun resume() {
        val stored = preferences()
        if (!stored.getBoolean(KEY_PAUSED, false)) return
        stored.edit().putBoolean(KEY_PAUSED, false).apply()
        val request = ModelWorkRequest(
            sourceType = stored.getString(KEY_SOURCE, null)?.let { name ->
                SourceType.entries.firstOrNull {
                    it.name ==
                        name
                }
            },
            limit = stored.getInt(KEY_LIMIT, ModelExtractionWorker.NO_LIMIT).takeIf {
                it !=
                    ModelExtractionWorker.NO_LIMIT
            },
        )
        enqueue(request, requiresCharging = false, ExistingWorkPolicy.KEEP)
    }

    /**
     * Keeps [request] as the work for [resume]; true while paused, when it must wait. A request
     * without a source (a live message) never replaces one with a source: after a restart only
     * the source's inbox brings the waiting messages back.
     */
    private fun remember(request: ModelWorkRequest): Boolean {
        val stored = preferences()
        if (request.sourceType != null || !stored.contains(KEY_SOURCE)) {
            stored.edit()
                .putString(KEY_SOURCE, request.sourceType?.name)
                .putInt(KEY_LIMIT, request.limit ?: ModelExtractionWorker.NO_LIMIT)
                .apply()
        }
        return stored.getBoolean(KEY_PAUSED, false)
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
        const val PREFERENCES = "valo.model_work"
        const val KEY_PAUSED = "paused"
        const val KEY_SOURCE = "source"
        const val KEY_LIMIT = "limit"
    }
}
