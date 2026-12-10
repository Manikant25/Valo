package com.manikant.valo.ai.llm.litertlm

import com.manikant.valo.ai.llm.litertlm.BackendAttempt.Outcome
import java.io.FileNotFoundException

/**
 * What is known about the backends for one model version on this device.
 *
 * @property chosen the backend that last loaded.
 * @property failed backends whose initialization threw or crashed the process; skipped next time.
 * @property loading the backend being initialized right now. Still set at the next launch means
 *   the process died inside native init (a GPU driver crash, say), so that backend counts as failed.
 */
data class BackendRecord(
    val chosen: LiteRtBackend? = null,
    val failed: Set<LiteRtBackend> = emptySet(),
    val loading: LiteRtBackend? = null,
)

/**
 * Remembers [BackendRecord]s across launches, keyed by model version. Implementations scope keys to
 * the device (and its OS build), so a GPU driver update gets a fresh try. [write] must be durable
 * when it returns: the "loading" marker is only useful if it survives a native crash right after.
 */
interface BackendStore {
    fun read(modelVersion: String): BackendRecord?

    fun write(modelVersion: String, record: BackendRecord)

    /** Forgets what was learned for [modelVersion], so every backend is tried again. */
    fun clear(modelVersion: String)
}

/** A [BackendStore] that lasts as long as the process: for tests and the benchmark app. */
class InMemoryBackendStore : BackendStore {
    private val records = mutableMapOf<String, BackendRecord>()

    @Synchronized
    override fun read(modelVersion: String): BackendRecord? = records[modelVersion]

    @Synchronized
    override fun write(modelVersion: String, record: BackendRecord) {
        records[modelVersion] = record
    }

    @Synchronized
    override fun clear(modelVersion: String) {
        records.remove(modelVersion)
    }
}

/** Which backend a load ended on, and why: for diagnostics, "Valo's brain" and the benchmark. */
data class BackendChoice(val backend: LiteRtBackend, val modelPath: String, val attempts: List<BackendAttempt>) {
    /** True when a backend earlier in the preferred order was skipped or failed. */
    val fellBack: Boolean get() = attempts.first().backend != backend
}

/** One backend considered during a load, in the configured order. */
data class BackendAttempt(val backend: LiteRtBackend, val outcome: Outcome, val detail: String? = null) {
    enum class Outcome {
        Loaded,

        /** Initialization threw; [detail] has the error. Remembered, so it's skipped next time. */
        Failed,

        /** The model file for this backend isn't there. Not remembered: a download may fix it. */
        ModelMissing,

        /** Skipped: it failed on an earlier load of this model version on this device. */
        FailedBefore,

        /** Skipped: the last launch died while initializing it (see [BackendRecord.loading]). */
        CrashedBefore,
    }
}

/** No backend could load the model. [attempts] says what happened to each; causes are suppressed. */
class NoBackendLoadedException(val attempts: List<BackendAttempt>) :
    IllegalStateException("No backend could load the model: $attempts")

/**
 * Tries backends in order until one initializes, remembering the outcome in [store] under
 * [modelVersion]:
 * - backends that failed before are skipped, except the last one in the order (the CPU floor:
 *   with nothing else left it is always tried, so one bad load can't disable the model for good);
 * - before each native init a "loading" marker is written, and cleared after, so a crash inside
 *   init is seen at the next launch and that backend is skipped from then on;
 * - a failed attempt's resources are released by [open] before the next backend is tried.
 *
 * [open] runs on the caller's thread; it throws [FileNotFoundException] when the backend's model
 * file is missing (tried next backend, nothing remembered) and anything else on init failure.
 */
internal class BackendFallback(private val store: BackendStore, private val modelVersion: String) {

    /** A backend to try and the model file to load on it. */
    data class Candidate(val backend: LiteRtBackend, val modelPath: String)

    fun <T> load(order: List<Candidate>, open: (Candidate) -> T): Pair<T, BackendChoice> {
        require(order.isNotEmpty()) { "No backends to try" }
        val stored = store.read(modelVersion) ?: BackendRecord()
        val crashedOn = stored.loading
        var record = recoverFromCrash(stored)
        val attempts = mutableListOf<BackendAttempt>()
        val errors = mutableListOf<Throwable>()

        for ((index, candidate) in order.withIndex()) {
            val backend = candidate.backend
            if (backend in record.failed && index != order.lastIndex) {
                val skipped = if (backend == crashedOn) Outcome.CrashedBefore else Outcome.FailedBefore
                attempts += BackendAttempt(backend, skipped)
                continue
            }
            record = record.copy(loading = backend)
            store.write(modelVersion, record)
            runCatching { open(candidate) }.fold(
                onSuccess = { loaded ->
                    record = BackendRecord(chosen = backend, failed = record.failed - backend)
                    store.write(modelVersion, record)
                    attempts += BackendAttempt(backend, Outcome.Loaded)
                    return loaded to BackendChoice(backend, candidate.modelPath, attempts.toList())
                },
                onFailure = { error ->
                    errors += error
                    record = if (error is FileNotFoundException) {
                        attempts += BackendAttempt(backend, Outcome.ModelMissing, error.message)
                        record.copy(loading = null)
                    } else {
                        attempts += BackendAttempt(backend, Outcome.Failed, error.toString())
                        record.copy(loading = null, failed = record.failed + backend)
                    }
                    store.write(modelVersion, record)
                },
            )
        }
        throw NoBackendLoadedException(attempts.toList()).apply { errors.forEach(::addSuppressed) }
    }

    /** A marker left from the last launch means it died in native init: that backend failed. */
    private fun recoverFromCrash(record: BackendRecord): BackendRecord {
        val crashed = record.loading ?: return record
        return record.copy(loading = null, failed = record.failed + crashed).also { store.write(modelVersion, it) }
    }
}
