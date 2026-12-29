package com.manikant.valo.feature.debug.impl.perf

import com.manikant.valo.ai.assistant.QuestionTimings
import com.manikant.valo.ai.assistant.Stage
import com.manikant.valo.ai.assistant.StageTime
import com.manikant.valo.ai.assistant.TurnKind
import com.manikant.valo.ai.assistant.TurnTime
import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.feature.debug.impl.spotcheck.QuestionResult
import com.manikant.valo.feature.debug.impl.spotcheck.SpotQuestion
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The Playground's way of asking (#282), for comparing with the chat on the same phone and model:
 * each question as one free-text turn on a fresh session with no system prompt, no tools, no
 * grammar and no checks. Run on the chat's model in `:llm` ([PerfRunConfig.Path.BARE]) it shows
 * what the chat's own work adds; on the Playground's in-process engine
 * ([PerfRunConfig.Path.PLAYGROUND]) it also shows the cost of the process hop.
 *
 * The answers aren't scored (nothing grounds them): only their times count. Each result carries
 * [QuestionTimings] with the session open and the one turn (as an answer turn), so the perf
 * summary's stage table reads the same as the chat's.
 */
internal class PlainTurns(private val nanoTime: () -> Long = System::nanoTime) {

    suspend fun ask(engine: LlmEngine, question: SpotQuestion): QuestionResult {
        val started = nanoTime()
        val stages = mutableListOf<StageTime>()
        val session = engine.openSession(SessionOptions())
        val opened = nanoTime()
        stages += StageTime(Stage.SESSION_OPEN, 0, millis(opened - started))
        var first: Long? = null
        var pieces = 0
        val text = StringBuilder()
        try {
            session.generate(question.question, GenerationOptions(maxOutputTokens = MAX_OUTPUT_TOKENS)).collect {
                if (first == null) first = nanoTime()
                pieces++
                text.append(it.text)
            }
            val ended = nanoTime()
            val turn = TurnTime(
                kind = TurnKind.ANSWER,
                constrained = false,
                firstTokenMs = first?.let { millis(it - opened) },
                pieces = pieces,
                stats = session.lastStats(),
            )
            stages += StageTime(Stage.TURN, millis(opened - started), millis(ended - opened), turn)
            val timings = QuestionTimings(
                stages = stages,
                firstAnswerMs = first?.let { millis(it - started) },
                totalMs = millis(ended - started),
                sessionOpenMs = millis(opened - started),
            )
            return QuestionResult(
                question = question,
                gate = "pass",
                outcome = "answered",
                row = buildJsonObject {
                    put("set", "questions")
                    put("id", question.id)
                    put("outcome", "answered")
                    put("plain", true)
                    put("answer_chars", text.length)
                    put("wall_ms", timings.totalMs)
                },
                wallMs = timings.totalMs,
                firstTokenMs = turn.firstTokenMs,
                timings = timings,
            )
        } finally {
            session.close()
        }
    }

    private fun millis(nanos: Long) = nanos / NANOS_PER_MILLI

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L

        /** The chat's ceiling (LocalModelEngine.MAX_OUTPUT_TOKENS), so long answers cost the same. */
        const val MAX_OUTPUT_TOKENS = 400
    }
}
