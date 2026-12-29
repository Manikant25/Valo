package com.manikant.valo.ai.assistant

import com.manikant.valo.ai.llm.GenerationStats

/** One part of a question's time (#282). */
enum class Stage(val key: String) {
    /** The ledger the tools read, as of now ([ToolLedgerSource]). */
    LEDGER("ledger"),

    /** The question's context: snapshot, terms, retrieved examples, its period and intent. */
    CONTEXT("context"),

    /** Waiting for the session opened in the background after the last question. */
    SESSION_WAIT("session_wait"),

    /** Loading the model, when it wasn't loaded. */
    MODEL_LOAD("model_load"),

    /** Opening a session (reading the system prompt) while the question waits for it. */
    SESSION_OPEN("session_open"),

    /** One model turn: send to last token. */
    TURN("turn"),

    /** A tool running on the ledger. */
    TOOL("tool"),

    /** The grounding and period checks on a finished answer. */
    CHECK("check"),
}

/** Why a model turn ran. */
enum class TurnKind(val key: String) {
    /** The question's first turn: pick a tool, or answer with none. */
    PICK("pick"),

    /** The answer from a tool's result. */
    ANSWER("answer"),

    /** Asked again after an answer with a number from nowhere. */
    RETRY_GROUNDING("retry_grounding"),

    /** Asked again after an answer or a result for another period. */
    RETRY_PERIOD("retry_period"),

    /** Asked again after a call with invalid arguments. */
    RETRY_INVALID("retry_invalid"),

    /** Asked again after a reply that looked like a call but wasn't. */
    RETRY_MALFORMED("retry_malformed"),
}

/**
 * One model turn's times: from the send to its first and its last piece of text, how many pieces
 * came, and what the runtime says about it ([stats]: its prefill and decode counts and rates).
 */
data class TurnTime(
    val kind: TurnKind,
    val constrained: Boolean,
    /** Null when the turn produced no text. */
    val firstTokenMs: Long?,
    val pieces: Int,
    val stats: GenerationStats? = null,
) {
    /** The runtime's own prefill time: its prefill tokens over its prefill rate. */
    val prefillMs: Double?
        get() = stats?.takeIf { it.prefillTokensPerSecond > 0 }
            ?.let { it.prefillTokens / it.prefillTokensPerSecond * MILLIS_PER_SECOND }
}

/** One stage: when it started (ms from the question's start) and how long it took. */
data class StageTime(val stage: Stage, val startMs: Long, val ms: Long, val turn: TurnTime? = null)

/**
 * Where one question's time went, stage by stage (#282), as [LocalModelEngine] saw it. The
 * stages run one after another on the question's path; anything not in them (events reaching the
 * collector, flow overhead) is the rest of [totalMs].
 */
data class QuestionTimings(
    val stages: List<StageTime>,
    /** From the question's start to its first answer text, or null when no answer text came. */
    val firstAnswerMs: Long?,
    val totalMs: Long,
    /**
     * How long opening the session this question ran on took, in the background or on the
     * question's path; null when the question needed no session.
     */
    val sessionOpenMs: Long? = null,
    /** Whether a session was prepared and already open when the question came; null when none was prepared. */
    val sessionReady: Boolean? = null,
) {
    val turns: List<TurnTime> get() = stages.mapNotNull { it.turn }

    /**
     * The question's times as flat numbers, for a perf row and its summary's percentiles. A
     * stage the question didn't go through is 0 (no wait, no load); a turn kind that didn't run
     * is left out, so its percentiles count only the questions that ran one.
     */
    fun breakdown(): Map<String, Number> = buildMap {
        put("total_ms", totalMs)
        firstAnswerMs?.let { put("first_answer_ms", it) }
        listOf(
            Stage.LEDGER,
            Stage.CONTEXT,
            Stage.SESSION_WAIT,
            Stage.MODEL_LOAD,
            Stage.SESSION_OPEN,
            Stage.TOOL,
            Stage.CHECK,
        )
            .forEach { stage -> put("${stage.key}_ms", sum(stage)) }
        sessionOpenMs?.let { put("session_prepared_open_ms", it) }
        val pick = stages.firstOrNull { it.turn?.kind == TurnKind.PICK }
        val answer = stages.firstOrNull { it.turn?.kind == TurnKind.ANSWER }
        pick?.let { putTurn("pick", it) }
        answer?.let { putTurn("answer", it) }
        val retries = stages.filter {
            it.turn != null && it.turn.kind != TurnKind.PICK &&
                it.turn.kind != TurnKind.ANSWER
        }
        put("retry_turns", retries.size)
        put("retry_ms", retries.sumOf { it.ms })
        put("other_ms", (totalMs - stages.sumOf { it.ms }).coerceAtLeast(0))
    }

    private fun sum(stage: Stage): Long = stages.filter { it.stage == stage }.sumOf { it.ms }

    private fun MutableMap<String, Number>.putTurn(name: String, stage: StageTime) {
        val turn = checkNotNull(stage.turn)
        put("${name}_ms", stage.ms)
        turn.firstTokenMs?.let {
            put("${name}_ttft_ms", it)
            put("${name}_decode_ms", stage.ms - it)
        }
        turn.prefillMs?.let { put("${name}_prefill_ms", Math.round(it)) }
        turn.stats?.let { stats ->
            put("${name}_prefill_tokens", stats.prefillTokens)
            put("${name}_decode_tokens", stats.decodeTokens)
            if (stats.decodeTokensPerSecond >
                0
            ) {
                put("${name}_decode_tok_s", Math.round(stats.decodeTokensPerSecond * TENTHS) / TENTHS)
            }
        }
    }

    private companion object {
        const val TENTHS = 10.0
    }
}

/** Gets every question's [QuestionTimings] when it ends, answered, failed or cancelled. */
fun interface TimingSink {
    fun question(timings: QuestionTimings)

    companion object {
        val NONE = TimingSink { }
    }
}

/**
 * Collects one question's stages. They mostly run one at a time; the context runs next to finding
 * the session, on another thread, so adding is synchronized and stages are kept in start order.
 */
internal class QuestionClock(private val nanoTime: () -> Long) {
    private val started = nanoTime()
    private val stages = mutableListOf<StageTime>()
    private var firstAnswer: Long? = null
    var sessionOpenMs: Long? = null
    var sessionReady: Boolean? = null

    fun now(): Long = nanoTime()

    /** Runs [block] as [stage]. */
    inline fun <T> stage(stage: Stage, block: () -> T): T {
        val start = now()
        try {
            return block()
        } finally {
            add(stage, start, now())
        }
    }

    fun add(stage: Stage, start: Long, end: Long, turn: TurnTime? = null) = synchronized(stages) {
        stages += StageTime(stage, millis(start - started), millis(end - start), turn)
        stages.sortBy { it.startMs }
    }

    /** [add] for a stage that ran alongside others (the context). */
    fun addLater(stage: Stage, start: Long, end: Long) = add(stage, start, end)

    fun answerShown() {
        if (firstAnswer == null) firstAnswer = now()
    }

    fun finish(): QuestionTimings = QuestionTimings(
        stages = synchronized(stages) { stages.toList() },
        firstAnswerMs = firstAnswer?.let { millis(it - started) },
        totalMs = millis(now() - started),
        sessionOpenMs = sessionOpenMs,
        sessionReady = sessionReady,
    )

    fun millis(nanos: Long): Long = nanos / NANOS_PER_MILLI
}

private const val NANOS_PER_MILLI = 1_000_000L
private const val MILLIS_PER_SECOND = 1_000.0
