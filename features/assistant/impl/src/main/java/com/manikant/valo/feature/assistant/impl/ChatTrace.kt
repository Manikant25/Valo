package com.manikant.valo.feature.assistant.impl

import android.os.Trace
import com.manikant.valo.ai.assistant.AssistantEvent
import java.util.concurrent.atomic.AtomicInteger

/**
 * Async trace sections around one question, for the first-token Macrobenchmark (#41,
 * `ChatFirstTokenBenchmark`, `TraceSectionMetric`): [FIRST_TOKEN] from the send to the first
 * answer text on screen, and [ANSWER] from the send to the end of the answer. A question that
 * ends without answer text (stopped by the gate, failed) closes both at its end.
 */
internal interface ChatTrace {
    /** Opens the sections for one question; [Question.end] must follow. */
    fun begin(): Question

    interface Question {
        fun on(event: AssistantEvent)

        fun end()
    }

    companion object {
        const val FIRST_TOKEN = "ValoChatFirstToken"
        const val ANSWER = "ValoChatAnswer"

        /** No tracing: unit tests, which have no `android.os.Trace`. */
        val NONE: ChatTrace = object : ChatTrace {
            override fun begin(): Question = object : Question {
                override fun on(event: AssistantEvent) = Unit

                override fun end() = Unit
            }
        }
    }
}

/** [ChatTrace] on `android.os.Trace`: shows in Perfetto and Macrobenchmark traces of profileable builds. */
internal object SystemChatTrace : ChatTrace {
    private val cookies = AtomicInteger()

    override fun begin(): ChatTrace.Question {
        val cookie = cookies.incrementAndGet()
        Trace.beginAsyncSection(ChatTrace.FIRST_TOKEN, cookie)
        Trace.beginAsyncSection(ChatTrace.ANSWER, cookie)
        return object : ChatTrace.Question {
            private var firstOpen = true
            private var answerOpen = true

            override fun on(event: AssistantEvent) {
                if (event is AssistantEvent.AnswerDelta) endFirst()
            }

            override fun end() {
                endFirst()
                if (answerOpen) {
                    answerOpen = false
                    Trace.endAsyncSection(ChatTrace.ANSWER, cookie)
                }
            }

            private fun endFirst() {
                if (firstOpen) {
                    firstOpen = false
                    Trace.endAsyncSection(ChatTrace.FIRST_TOKEN, cookie)
                }
            }
        }
    }
}
