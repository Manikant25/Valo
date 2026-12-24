package com.manikant.valo.ai.modelstore

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Process
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * [ModelStore] on WorkManager ([ModelDownloadWorker], one unique job) and SharedPreferences (the
 * user's choices). The device gate reads `ActivityManager.MemoryInfo`: `advertisedMem` on API 34+,
 * else `totalMem`, and the 64-bit ABIs the app's process can use ([DeviceGate]).
 */
class WorkManagerModelStore(
    private val context: Context,
    scope: CoroutineScope,
    ioDispatcher: CoroutineDispatcher,
    override val model: CatalogModel = ModelCatalog.brain,
) : ModelStore {

    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    private val preferences: SharedPreferences by lazy {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    }

    private val tier: DeviceTier by lazy { DeviceGate.tier(model, deviceMemory(), processAbis64()) }

    private val modelsDir: File get() = ModelStorage.modelsDir(context)

    private val finalFile: File get() = File(modelsDir, model.fileName)

    private val partialFile: File get() = File(modelsDir, model.fileName + ModelDownloader.PARTIAL_SUFFIX)

    private val mutableSettings by lazy {
        MutableStateFlow(
            ModelSettings(
                allowMobileData = preferences.getBoolean(KEY_ALLOW_MOBILE, false),
                useLite = preferences.getBoolean(KEY_USE_LITE, false),
            ),
        )
    }

    override val settings: StateFlow<ModelSettings> get() = mutableSettings.asStateFlow()

    /** Bumped when files change outside the job (delete), so [state] looks again. */
    private val filesChanged = MutableStateFlow(0)

    override val state: StateFlow<ModelState> by lazy {
        combine(
            workManager.getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.UNIQUE_NAME),
            mutableSettings,
            filesChanged,
        ) { infos, settings, _ ->
            ModelStates.derive(tier, settings, readyFile() != null, partialFile.length(), snapshot(infos))
        }
            .flowOn(ioDispatcher)
            .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), initialState())
    }

    override fun deviceCheck(): DeviceCheck {
        val memory = deviceMemory()
        return DeviceCheck(tier, DeviceGate.nominalGb(memory), context.filesDir.usableSpace)
    }

    override fun download() {
        if (liteCause() != null) return
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf(ModelDownloadWorker.KEY_MODEL to model.id))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkPolicy.networkType(settings.value.allowMobileData))
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(ModelDownloadWorker.UNIQUE_NAME, ExistingWorkPolicy.KEEP, request)
    }

    override fun cancel() {
        workManager.cancelUniqueWork(ModelDownloadWorker.UNIQUE_NAME)
    }

    override fun delete() {
        cancel()
        finalFile.delete()
        partialFile.delete()
        filesChanged.value++
    }

    override fun setAllowMobileData(allow: Boolean) {
        preferences.edit { putBoolean(KEY_ALLOW_MOBILE, allow) }
        mutableSettings.value = mutableSettings.value.copy(allowMobileData = allow)
        // A queued or running download takes the new network rule: restart it (it resumes).
        val current = state.value
        if (current is ModelState.Waiting || current is ModelState.Downloading) {
            cancel()
            download()
        }
    }

    override fun setUseLite(useLite: Boolean) {
        preferences.edit { putBoolean(KEY_USE_LITE, useLite) }
        mutableSettings.value = mutableSettings.value.copy(useLite = useLite)
        if (useLite) cancel()
    }

    override fun liteCause(): LiteCause? = when {
        tier == DeviceTier.Unsupported -> LiteCause.DeviceTooSmall
        mutableSettings.value.useLite -> LiteCause.UserChoice
        else -> null
    }

    override fun readyFile(): File? = finalFile.takeIf { it.isFile && it.length() == model.integrity.sizeBytes }

    private fun initialState(): ModelState = when (val cause = liteCause()) {
        null -> ModelState.NotDownloaded()
        else -> ModelState.Lite(cause)
    }

    private fun deviceMemory(): DeviceMemory {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
        val advertised = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) info.advertisedMem else 0L
        return DeviceMemory(totalBytes = info.totalMem, advertisedBytes = advertised.takeIf { it > 0 })
    }

    private fun snapshot(infos: List<WorkInfo>): WorkSnapshot? {
        val info = infos.firstOrNull { !it.state.isFinished } ?: infos.lastOrNull() ?: return null
        return when (info.state) {
            WorkInfo.State.RUNNING -> {
                val progress = info.progress
                val phase = if (progress.getString(ModelDownloadWorker.KEY_PHASE) ==
                    ModelDownloadWorker.PHASE_VERIFYING
                ) {
                    WorkSnapshot.Phase.Verifying
                } else {
                    WorkSnapshot.Phase.Downloading
                }
                WorkSnapshot(
                    phase = phase,
                    downloadedBytes = progress.getLong(ModelDownloadWorker.KEY_DOWNLOADED, 0),
                    totalBytes = progress.getLong(ModelDownloadWorker.KEY_TOTAL, model.integrity.sizeBytes),
                )
            }

            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> WorkSnapshot(WorkSnapshot.Phase.Queued)

            WorkInfo.State.FAILED -> WorkSnapshot(
                phase = WorkSnapshot.Phase.Failed,
                failure = info.outputData.getString(ModelDownloadWorker.KEY_FAILURE)
                    ?.let { name -> FailureKind.entries.firstOrNull { it.name == name } }
                    ?: FailureKind.Network,
                neededBytes = info.outputData.getLong(ModelDownloadWorker.KEY_NEEDED, 0),
            )

            WorkInfo.State.SUCCEEDED -> WorkSnapshot(WorkSnapshot.Phase.Finished)

            WorkInfo.State.CANCELLED -> null
        }
    }

    private companion object {
        const val PREFERENCES = "valo_model_store"
        const val KEY_ALLOW_MOBILE = "allow_mobile_data"
        const val KEY_USE_LITE = "use_lite"
        const val BACKOFF_SECONDS = 30L
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/**
 * The 64-bit ABIs this process can load native code for: none when it runs 32-bit (a 32-bit-only
 * phone), where the APK has no LiteRT-LM runtime.
 */
private fun processAbis64(): List<String> = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS.toList() else emptyList()
