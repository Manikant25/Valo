package com.manikant.valo.ai.assistant.review

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.LlmCapabilities
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.SessionState
import com.manikant.valo.ai.llm.Token
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.review.FactKind
import com.manikant.valo.domain.review.FactLine
import com.manikant.valo.domain.review.MonthlyReview
import com.manikant.valo.domain.review.ReviewFact
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Month
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class MonthlyReviewWriterTest {

    private val review = MonthlyReview(
        month = DateRange.month(2026, Month.NOVEMBER),
        monthName = "November",
        previousMonthName = "October",
        facts = listOf(
            ReviewFact(
                kind = FactKind.TOTAL,
                title = "Spent in November",
                headline = "€880",
                caption = "12% less than October (€1,000)",
                lines = listOf(FactLine("Transactions", "42"), FactLine("October", "€1,000")),
                pill = "12% less",
                sentence = "In November you spent €880 across 42 transactions, 12% less than October's €1,000.",
            ),
            ReviewFact(
                kind = FactKind.TOP_CATEGORIES,
                title = "Where it went",
                headline = "Groceries",
                caption = "€300, 34% of your spending",
                lines = listOf(FactLine("Groceries", "€300"), FactLine("Dining out", "€150")),
                sentence = "Groceries took the most at €300 (34%), then dining out (€150).",
            ),
            ReviewFact(
                kind = FactKind.RECURRING,
                title = "Recurring payments",
                headline = "€42.99",
                caption = "2 payments, 1 subscription",
                lines = listOf(FactLine("City Gym", "€30"), FactLine("Streamly", "€12.99")),
                sentence = "Recurring payments came to €42.99 across 2 payments. " +
                    "Streamly went up from €9.99 to €12.99.",
            ),
        ),
    )

    private val grounded = "November was a calmer month: you spent €880 across 42 transactions, 12% less than " +
        "October's €1,000. Groceries took the most at €300, then dining out at €150. Recurring payments came to " +
        "€42.99, and Streamly went up from €9.99 to €12.99."

    private fun writer(
        engine: LlmEngine?,
        timeoutSeconds: Int = 60,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
    ) = MonthlyReviewWriter(model = { engine }, timeout = timeoutSeconds.seconds, dispatcher = dispatcher)

    @Test
    fun `a grounded rewrite is shown`() = runTest {
        val engine = FakeLlm(grounded)
        val paragraph = writer(engine, dispatcher = StandardTestDispatcher(testScheduler)).write(review)
        assertEquals(ReviewSource.MODEL, paragraph.source)
        assertNull(paragraph.fallback)
        assertEquals(grounded, paragraph.text)
        // The prompt carries the facts' sentences, and the session the rules.
        assertTrue(engine.prompts.single().contains(review.facts.first().sentence))
        assertTrue(engine.systemPrompts.single()!!.contains("Never give advice"))
        assertTrue(engine.closed)
    }

    @Test
    fun `lite mode gives the template`() = runTest {
        val paragraph = writer(null, dispatcher = StandardTestDispatcher(testScheduler)).write(review)
        assertEquals(ReviewParagraph(review.template, ReviewSource.TEMPLATE, ReviewFallback.NO_MODEL), paragraph)
    }

    @Test
    fun `a number from nowhere gives the template`() = runTest {
        val paragraph = writer(
            FakeLlm("You spent €880 in November, about €29 a day."),
            dispatcher = StandardTestDispatcher(testScheduler),
        ).write(review)
        assertEquals(ReviewSource.TEMPLATE, paragraph.source)
        assertEquals(ReviewFallback.UNGROUNDED, paragraph.fallback)
        assertEquals(review.template, paragraph.text)
    }

    @Test
    fun `a name from nowhere gives the template`() = runTest {
        val paragraph = writer(
            FakeLlm("You spent €880 in November, mostly at Megamart on groceries."),
            dispatcher = StandardTestDispatcher(testScheduler),
        ).write(review)
        assertEquals(ReviewFallback.UNKNOWN_NAME, paragraph.fallback)
    }

    @Test
    fun `advice gives the template`() = runTest {
        val paragraph = writer(
            FakeLlm("You spent €880 in November. You should cut back on dining out."),
            dispatcher = StandardTestDispatcher(testScheduler),
        ).write(review)
        assertEquals(ReviewFallback.ADVICE, paragraph.fallback)
    }

    @Test
    fun `a long or empty rewrite gives the template`() = runTest {
        val long = List(MonthlyReviewWriter.MAX_WORDS + 1) { "calm" }.joinToString(" ")
        val dispatcher = StandardTestDispatcher(testScheduler)
        assertEquals(ReviewFallback.TOO_LONG, writer(FakeLlm(long), dispatcher = dispatcher).write(review).fallback)
        assertEquals(ReviewFallback.BLANK, writer(FakeLlm("  "), dispatcher = dispatcher).write(review).fallback)
    }

    @Test
    fun `a slow model times out to the template and its turn is stopped`() = runTest {
        val engine = FakeLlm(grounded, hang = true)
        val paragraph = writer(
            engine,
            timeoutSeconds = 5,
            dispatcher = StandardTestDispatcher(testScheduler),
        ).write(review)
        assertEquals(ReviewFallback.TIMEOUT, paragraph.fallback)
        assertEquals(review.template, paragraph.text)
        assertTrue(engine.closed)
    }

    @Test
    fun `a model error gives the template`() = runTest {
        val paragraph = writer(
            FakeLlm(grounded, failure = IllegalStateException("runtime died")),
            dispatcher = StandardTestDispatcher(testScheduler),
        ).write(review)
        assertEquals(ReviewFallback.MODEL_ERROR, paragraph.fallback)
    }

    @Test
    fun `an empty month never asks the model`() = runTest {
        val engine = FakeLlm(grounded)
        val empty = review.copy(facts = emptyList())
        val paragraph = writer(engine, dispatcher = StandardTestDispatcher(testScheduler)).write(empty)
        assertEquals(ReviewFallback.EMPTY, paragraph.fallback)
        assertTrue(engine.prompts.isEmpty())
    }

    @Test
    fun `quotes and line breaks around the reply are cleaned`() = runTest {
        val paragraph = writer(
            FakeLlm(
                """
                "$grounded
                "
                """.trimIndent(),
            ),
            dispatcher = StandardTestDispatcher(testScheduler),
        ).write(review)
        assertEquals(grounded, paragraph.text)
    }

    /** Replies [reply] a few characters per token, or never ([hang]), or fails with [failure]. */
    private class FakeLlm(
        private val reply: String,
        private val hang: Boolean = false,
        private val failure: Exception? = null,
    ) : LlmEngine {
        val prompts = mutableListOf<String>()
        val systemPrompts = mutableListOf<String?>()
        var closed = false

        override val capabilities =
            LlmCapabilities(constrainedJson = false, forkReusesCache = false, reportsStats = false)
        override var isLoaded = true

        override suspend fun load() = Unit

        override suspend fun unload() = Unit

        override fun close() = Unit

        override suspend fun openSession(options: SessionOptions): LlmSession {
            systemPrompts += options.systemPrompt
            return object : LlmSession {
                override val state = SessionState.Ready

                override fun generate(prompt: String, options: GenerationOptions): Flow<Token> = flow {
                    prompts += prompt
                    failure?.let { throw it }
                    if (hang) {
                        delay(1)
                        awaitCancellation()
                    }
                    reply.chunked(CHUNK).forEach { emit(Token(it)) }
                }

                override suspend fun fork(): LlmSession = error("not used")

                override suspend fun tokenCount(): Int = 0

                override fun lastStats(): GenerationStats? = null

                override fun close() {
                    closed = true
                }
            }
        }

        private companion object {
            const val CHUNK = 4
        }
    }
}
