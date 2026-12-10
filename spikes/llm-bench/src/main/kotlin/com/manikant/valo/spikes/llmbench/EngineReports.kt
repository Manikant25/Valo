package com.manikant.valo.spikes.llmbench

import com.manikant.valo.ai.llm.litertlm.BackendChoice
import com.manikant.valo.ai.llm.litertlm.BackendRecord
import com.manikant.valo.ai.llm.litertlm.BackendStore
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.Serializable
import java.io.File

/** The engine checks a run does (`--es check`, comma-separated); see [EngineChecks]. */
enum class EngineCheck(val id: String) {
    Choice("choice"),
    Fallback("fallback"),
    Cancel("cancel"),
    Tokens("tokens"),
    Mtp("mtp"),

    /** First launch of the crash-marker check: dies inside GPU init on purpose. */
    CrashArm("crash-arm"),

    /** As [CrashArm], but GPU init itself aborts the process, on a file of random bytes. */
    CrashArmAbort("crash-arm-abort"),

    /** Second launch: reads the marker the first one left and loads again. */
    CrashVerify("crash-verify"),
    ;

    companion object {
        /** What a run does without `--es check`: every check that leaves the process alive. */
        val default: Set<EngineCheck> = setOf(Choice, Fallback, Cancel, Tokens, Mtp)

        fun parse(value: String?): Set<EngineCheck> {
            if (value.isNullOrBlank() || value == "all") return default
            return value.split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { id ->
                requireNotNull(entries.firstOrNull { it.id == id }) { "Unknown engine check: $id" }
            }.toSet()
        }
    }
}

@Serializable
data class AttemptReport(val backend: String, val outcome: String, val detail: String? = null)

/** [BackendChoice] in the result file, plus whether speculative decoding is on for the backend. */
@Serializable
data class ChoiceReport(
    val backend: String,
    val modelFile: String,
    val fellBack: Boolean,
    val speculativeDecoding: Boolean,
    val attempts: List<AttemptReport>,
) {
    companion object {
        fun from(choice: BackendChoice, config: LiteRtLlmConfig) = ChoiceReport(
            backend = choice.backend.label,
            modelFile = File(choice.modelPath).name,
            fellBack = choice.fellBack,
            speculativeDecoding = config.speculativeDecodingOn(choice.backend),
            attempts = choice.attempts.map { AttemptReport(it.backend.label, it.outcome.name, it.detail) },
        )
    }
}

/** A [BackendRecord] as read back from the store. */
@Serializable
data class RecordReport(val chosen: String?, val failed: List<String>, val loading: String?) {
    companion object {
        fun from(record: BackendRecord?): RecordReport? = record?.let {
            RecordReport(
                chosen = it.chosen?.label,
                failed = it.failed.map { backend -> backend.label }.sorted(),
                loading = it.loading?.label,
            )
        }
    }
}

val LiteRtBackend.label: String get() = name.lowercase()

/**
 * A [BackendStore] that lets the crash-marker check see the engine write its "loading [backend]"
 * marker, so it can kill the process while that backend's native init is running.
 */
class MarkerWatchStore(private val delegate: BackendStore, private val backend: LiteRtBackend) : BackendStore {

    /** Completes with the record once the marker for [backend] is written (and durable). */
    val markerWritten = CompletableDeferred<BackendRecord>()

    override fun read(modelVersion: String): BackendRecord? = delegate.read(modelVersion)

    override fun write(modelVersion: String, record: BackendRecord) {
        delegate.write(modelVersion, record)
        if (record.loading == backend) markerWritten.complete(record)
    }

    override fun clear(modelVersion: String) = delegate.clear(modelVersion)
}

/** A follow-up that worked, in [CancelRep]. */
const val OK = "ok"

/** One cancelled turn: [afterChunks] streamed chunks were asked for before cancelling. */
@Serializable
data class CancelRep(
    val afterChunks: Int,
    /** Chunks received when the cancel was sent (may pass [afterChunks] by one or two). */
    val chunksAtCancel: Int,
    /** From cancelling the collector to its end: the engine waits for the runtime's callback. */
    val cancelToEndMs: Double,
    /** The collector ended before the cancel timeout: the runtime confirmed the cancel. */
    val idleAfterCancel: Boolean,
    /** The session's state right after the cancel; `Cancelled` since #72. */
    val stateAfterCancel: String,
    /** The first of [followUps] worked. */
    val followUpOk: Boolean,
    /**
     * Short turns on the same session, one after another, right after the cancel: "ok" or the error
     * (`SessionCancelledException` since #72; the runtime's `Task cancelled` before).
     */
    val followUps: List<String>,
    /** A short turn on a fork of the cancelled session: "ok" or the error. */
    val forkAfterCancel: String,
    val errors: List<String>,
)

@Serializable
data class CancelSummary(
    val afterChunks: Int,
    val reps: Int,
    val cancelToEndMs: Summary?,
    /** Reps where the session was still busy after the cancel: the runtime didn't confirm in time. */
    val notConfirmed: Int,
    val followUpFailed: Int,
    /** Reps where a later follow-up (not the first) failed too. */
    val laterFollowUpsFailed: Int,
    val forkAfterCancelFailed: Int,
    val repsWithErrors: Int,
) {
    companion object {
        fun of(afterChunks: Int, reps: List<CancelRep>) = CancelSummary(
            afterChunks = afterChunks,
            reps = reps.size,
            cancelToEndMs = reps.map { it.cancelToEndMs }.takeIf { it.isNotEmpty() }?.let(Stats::summarize),
            notConfirmed = reps.count { !it.idleAfterCancel },
            followUpFailed = reps.count { !it.followUpOk },
            laterFollowUpsFailed = reps.count { rep -> rep.followUps.drop(1).any { it != OK } },
            forkAfterCancelFailed = reps.count { it.forkAfterCancel != OK },
            repsWithErrors = reps.count { it.errors.isNotEmpty() },
        )
    }
}

/**
 * `session.tokenCount()` around one turn, against the runtime's own prefill and decode counts for
 * that turn: [after] should be [before] + prefill + decode.
 */
@Serializable
data class TokenCountCase(
    val label: String,
    val before: Int,
    val after: Int,
    val prefillTokens: Int?,
    val decodeTokens: Int?,
    val chunks: Int,
    val expectedAfter: Int?,
    val difference: Int?,
    val matches: Boolean,
) {
    companion object {
        /** Decode tokens fall back to [chunks] when the runtime reports no stats. */
        fun of(label: String, before: Int, after: Int, turn: TurnMeasure): TokenCountCase {
            val decode = turn.runtimeDecodeTokens ?: turn.chunks
            val expected = turn.runtimePrefillTokens?.let { before + it + decode }
            return TokenCountCase(
                label = label,
                before = before,
                after = after,
                prefillTokens = turn.runtimePrefillTokens,
                decodeTokens = turn.runtimeDecodeTokens,
                chunks = turn.chunks,
                expectedAfter = expected,
                difference = expected?.let { after - it },
                matches = expected == after,
            )
        }
    }
}
