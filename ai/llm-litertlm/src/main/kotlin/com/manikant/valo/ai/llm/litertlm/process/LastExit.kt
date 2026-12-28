package com.manikant.valo.ai.llm.litertlm.process

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.manikant.valo.ai.llm.litertlm.BackendStore

/**
 * How the last `:llm` process ended, as far as the backend choice cares: a crash (the native init
 * may be at fault) or a kill from outside (the low-memory killer, `am kill`, the user), which says
 * nothing about the backend.
 */
internal enum class LastExit {
    /** It crashed, or nothing says otherwise: the "loading" marker counts against its backend. */
    CRASHED,

    /** Something outside killed it: the backend it was loading did nothing wrong. */
    KILLED,
}

/**
 * The process died while a backend was initializing ([com.manikant.valo.ai.llm.litertlm.BackendRecord.loading]
 * still set) but was killed, not crashed (#287): clear the marker, so the backend isn't skipped from
 * then on. A low-memory kill in the middle of a GPU init would otherwise put the model on the CPU
 * for good. A real crash keeps the marker, and [com.manikant.valo.ai.llm.litertlm.BackendFallback]
 * skips that backend as before.
 */
internal fun forgiveKilledInit(store: BackendStore, modelVersion: String, lastExit: LastExit) {
    if (lastExit != LastExit.KILLED) return
    val record = store.read(modelVersion) ?: return
    if (record.loading != null) store.write(modelVersion, record.copy(loading = null))
}

/** How [reason] (and [status], the signal for a signalled exit) reads for [LastExit]. */
internal fun lastExitOf(reason: Int, status: Int): LastExit = when (reason) {
    ApplicationExitInfo.REASON_LOW_MEMORY,
    ApplicationExitInfo.REASON_USER_REQUESTED,
    ApplicationExitInfo.REASON_USER_STOPPED,
    ApplicationExitInfo.REASON_DEPENDENCY_DIED,
    ApplicationExitInfo.REASON_OTHER,
    ApplicationExitInfo.REASON_EXIT_SELF,
    -> LastExit.KILLED

    // The low-memory killer's SIGKILL shows as a signal on phones whose lmkd doesn't report it.
    ApplicationExitInfo.REASON_SIGNALED -> if (status == SIGKILL) LastExit.KILLED else LastExit.CRASHED

    else -> LastExit.CRASHED
}

/** How the last process named [processName] of this app ended; [LastExit.CRASHED] if unknown. */
internal fun lastExit(context: Context, processName: String): LastExit {
    val read = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        runCatching {
            context.getSystemService(ActivityManager::class.java)
                ?.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS)
                ?.firstOrNull { it.processName == processName }
                ?.let { lastExitOf(it.reason, it.status) }
        }.getOrNull()
    } else {
        null
    }
    return read ?: LastExit.CRASHED
}

private const val MAX_EXITS = 16
private const val SIGKILL = 9
