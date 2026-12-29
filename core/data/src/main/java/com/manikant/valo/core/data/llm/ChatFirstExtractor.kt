package com.manikant.valo.core.data.llm

import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ingest.llm.LlmExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * [inner], giving way to the chat (#282). Chat and extraction share one model, and the runtime
 * runs one turn at a time: a chat question asked during a backfill waited for the extraction in
 * front of it, 14 s on the Fold4 (an extraction there takes many seconds), so the first words came
 * after ~22 s instead of ~4.
 *
 * So an extraction starts only while no chat question runs ([chats] is 0), and one that is running
 * when a question comes is stopped and asked again once the chat is done. Its turn runs on a fork
 * of the extraction session, so stopping it costs that message's work only. A message that keeps
 * being interrupted still gets read: each try starts once the chat is idle.
 */
internal class ChatFirstExtractor(
    private val inner: LlmExtractor,
    /** Chat questions running on the model now. */
    private val chats: StateFlow<Int>,
) : LlmExtractor {

    override suspend fun extract(request: ExtractionRequest): LlmExtraction? {
        while (true) {
            chats.first { it == 0 }
            when (val attempt = attempt(request)) {
                is Attempt.Done -> return attempt.extraction
                Attempt.Yielded -> Unit
            }
        }
    }

    private suspend fun attempt(request: ExtractionRequest): Attempt = coroutineScope {
        val work = async { inner.extract(request) }
        var yielded = false
        val watch = launch {
            chats.first { it > 0 }
            yielded = true
            work.cancel(YieldToChat())
        }
        try {
            Attempt.Done(work.await())
        } catch (e: CancellationException) {
            // Only our own stop for the chat is retried; anything else (the caller cancelled) goes on.
            if (yielded && work.isCancelled && isActive) Attempt.Yielded else throw e
        } finally {
            watch.cancel()
        }
    }

    private sealed interface Attempt {
        class Done(val extraction: LlmExtraction?) : Attempt

        data object Yielded : Attempt
    }

    /** The extraction was stopped so a chat question could use the model. */
    private class YieldToChat : CancellationException("A chat question needs the model")
}
