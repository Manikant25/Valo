package com.manikant.valo.feature.debug.impl.spotcheck

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.Token
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.Collections

/** One model turn: wall time from the call to the last token, time to the first token, and the runtime's numbers. */
internal data class TimedTurn(
    val wallMs: Long,
    /** Null when the turn produced no token. */
    val firstTokenMs: Long?,
    val stats: GenerationStats?,
    /** Grammar-constrained (a tool pick or an extraction) rather than free text. */
    val constrained: Boolean,
)

/**
 * The app's model, as it is, with every turn on its sessions and their forks timed into [turns].
 * Only the spot check wraps it; the model it wraps is the one the chat and the pipeline share, so
 * [close] does nothing (the model's owner unloads it).
 */
internal class TimedLlmEngine(
    val inner: LlmEngine,
    private val nanoTime: () -> Long = System::nanoTime,
    /** Perf runs only (#282): send every turn without its JSON schema, to time what the grammar costs. */
    private val unconstrained: () -> Boolean = { false },
) : LlmEngine by inner {

    private val recorded: MutableList<TimedTurn> = Collections.synchronizedList(mutableListOf())

    /** The turns since the last [take], oldest first. */
    fun take(): List<TimedTurn> = synchronized(recorded) { recorded.toList().also { recorded.clear() } }

    override suspend fun openSession(options: SessionOptions): LlmSession = Session(inner.openSession(options))

    override fun generate(prompt: String, options: GenerationOptions): Flow<Token> = flow {
        openSession().use { session -> session.generate(prompt, options).collect { emit(it) } }
    }

    override fun close() = Unit

    private inner class Session(private val session: LlmSession) : LlmSession by session {

        override fun generate(prompt: String, options: GenerationOptions): Flow<Token> = flow {
            val sent = if (unconstrained()) options.copy(jsonSchema = null) else options
            val started = nanoTime()
            var first: Long? = null
            session.generate(prompt, sent).collect { token ->
                if (first == null) first = nanoTime()
                emit(token)
            }
            recorded += TimedTurn(
                wallMs = millis(nanoTime() - started),
                firstTokenMs = first?.let { millis(it - started) },
                stats = session.lastStats(),
                constrained = sent.jsonSchema != null,
            )
        }

        override suspend fun fork(): LlmSession = Session(session.fork())
    }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L

        fun millis(nanos: Long) = nanos / NANOS_PER_MILLI
    }
}
