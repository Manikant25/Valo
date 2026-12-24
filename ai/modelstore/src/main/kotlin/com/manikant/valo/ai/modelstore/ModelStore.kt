package com.manikant.valo.ai.modelstore

import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Why Valo runs in lite mode (templates and deterministic features only, no model). */
enum class LiteCause {
    /**
     * The phone can't run the model ([DeviceTier.Unsupported]): too little memory, or no 64-bit ABI
     * the runtime ships for (a 32-bit-only phone, which in practice is also below the memory floor).
     */
    DeviceTooSmall,

    /** The user chose Valo Lite (onboarding O-05 or Settings → Valo's brain). */
    UserChoice,
}

/** Why the last download failed, as the UI tells it. */
enum class FailureKind {
    NotEnoughSpace,
    Network,
    Server,

    /** The file arrived but didn't match the catalogue's SHA-256 or size; it was deleted. */
    Corrupt,

    /** A redirect pointed outside the allowed hosts. */
    BlockedHost,
}

/** Where Valo's brain is, for the onboarding screen (O-05), Settings → Valo's brain and the engine. */
sealed interface ModelState {
    /** Not on the phone. [partialBytes] were kept from a stopped download and will be resumed. */
    data class NotDownloaded(val partialBytes: Long = 0) : ModelState

    /** Queued, waiting for a network it may use: Wi-Fi when [wifiOnly]. */
    data class Waiting(val wifiOnly: Boolean, val downloadedBytes: Long) : ModelState

    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : ModelState {
        val fraction: Float get() = if (totalBytes >
            0
        ) {
            (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        } else {
            0f
        }
    }

    /** All bytes are in; checking the SHA-256 before the file is used. */
    data object Verifying : ModelState

    /** Downloaded and verified: the model's features are on. */
    data object Ready : ModelState

    /** The last download failed; [neededBytes] is set for [FailureKind.NotEnoughSpace]. */
    data class Failed(val kind: FailureKind, val neededBytes: Long = 0) : ModelState

    /** No model: deterministic features only. */
    data class Lite(val cause: LiteCause) : ModelState
}

/** What the device check found, for the download choice (O-05) and T-05. */
data class DeviceCheck(val tier: DeviceTier, val memoryGb: Int, val freeBytes: Long)

/** The user's download choices. Wi-Fi only (no mobile data) by default. */
data class ModelSettings(val allowMobileData: Boolean = false, val useLite: Boolean = false)

/**
 * Valo's brain: the catalogue model for this app version, its download and the device gate. Bound
 * in Koin by [modelStoreModule]. Onboarding (O-05) calls [deviceCheck] to pick its screen, then
 * [download] or [setUseLite]; "Later" calls nothing.
 */
interface ModelStore {
    val model: CatalogModel

    val state: StateFlow<ModelState>

    val settings: StateFlow<ModelSettings>

    /** Memory tier and free space. Reads the disk: call it off the main thread. */
    fun deviceCheck(): DeviceCheck

    /**
     * Starts (or resumes) the download in the background, over Wi-Fi only unless mobile data is
     * allowed. Does nothing in lite mode or when the file is already there.
     */
    fun download()

    /** Stops the download; the bytes so far are kept and [download] resumes from them. */
    fun cancel()

    /** Stops any download and deletes the model and any partial file. Reads the disk. */
    fun delete()

    /** Lets the download use mobile data; a queued download picks the change up. */
    fun setAllowMobileData(allow: Boolean)

    /** Valo Lite by choice: stops any download (the file, if there, is kept but not used). */
    fun setUseLite(useLite: Boolean)

    /** Why the app is in lite mode, or null if the model may be used. Cheap: no disk access. */
    fun liteCause(): LiteCause?

    /** The verified model file when it is in place (a size check, no hashing), else null. */
    fun readyFile(): File?
}

/** What the download job reports, read back from WorkManager. */
internal data class WorkSnapshot(
    val phase: Phase,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val failure: FailureKind? = null,
    val neededBytes: Long = 0,
) {
    enum class Phase { Queued, Downloading, Verifying, Failed, Finished }
}

/** The pure part of [ModelStore.state], so the rules are tested without WorkManager. */
internal object ModelStates {

    fun derive(
        tier: DeviceTier,
        settings: ModelSettings,
        ready: Boolean,
        partialBytes: Long,
        work: WorkSnapshot?,
    ): ModelState = when {
        tier == DeviceTier.Unsupported -> ModelState.Lite(LiteCause.DeviceTooSmall)

        settings.useLite -> ModelState.Lite(LiteCause.UserChoice)

        work?.phase == WorkSnapshot.Phase.Verifying -> ModelState.Verifying

        work?.phase == WorkSnapshot.Phase.Downloading ->
            ModelState.Downloading(maxOf(work.downloadedBytes, partialBytes), work.totalBytes)

        work?.phase == WorkSnapshot.Phase.Queued -> ModelState.Waiting(!settings.allowMobileData, partialBytes)

        ready -> ModelState.Ready

        work?.phase == WorkSnapshot.Phase.Failed && work.failure != null ->
            ModelState.Failed(work.failure, work.neededBytes)

        else -> ModelState.NotDownloaded(partialBytes)
    }
}
