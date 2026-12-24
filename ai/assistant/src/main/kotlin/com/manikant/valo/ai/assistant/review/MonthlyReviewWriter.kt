package com.manikant.valo.ai.assistant.review

import com.manikant.valo.ai.assistant.SafetyGate
import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.domain.review.MonthlyReview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.fold
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Who wrote the review's paragraph. */
enum class ReviewSource {
    /** The model's rewrite, which passed every check. */
    MODEL,

    /** The composer's sentences ([MonthlyReview.template]). */
    TEMPLATE,
}

/** Why the paragraph is the template and not the model's rewrite. */
enum class ReviewFallback {
    /** Nothing to rewrite: the month has no facts. */
    EMPTY,

    /** Lite mode, no model on the phone, or it couldn't be loaded. */
    NO_MODEL,

    /** The model took longer than the writer waits. */
    TIMEOUT,

    /** The model failed while writing. */
    MODEL_ERROR,

    /** The rewrite was empty. */
    BLANK,

    /** Longer than [MonthlyReviewWriter.MAX_WORDS] words. */
    TOO_LONG,

    /** It gave advice: the safety gate stops it, or it tells the user what to do. */
    ADVICE,

    /** A number in it isn't one of the facts' ([com.manikant.valo.ai.assistant.GroundingChecker]). */
    UNGROUNDED,

    /** A name in it (a merchant, a category, a place) isn't one of the facts'. */
    UNKNOWN_NAME,
}

/** The review's paragraph, who wrote it, and why the template was used when it was. */
data class ReviewParagraph(val text: String, val source: ReviewSource, val fallback: ReviewFallback? = null) {
    companion object {
        /** The template for [review], for [fallback] (or while the model hasn't answered yet, with none). */
        fun template(review: MonthlyReview, fallback: ReviewFallback? = null) =
            ReviewParagraph(review.template, ReviewSource.TEMPLATE, fallback)
    }
}

/**
 * Writes the monthly review's paragraph (APP_SPEC H-04, #46): the on-device model rewrites the
 * composer's facts as a short, calm paragraph, and the rewrite is shown only if it passes every
 * check in [ReviewChecks] (at most [MAX_WORDS] words, no advice, every number and name from the
 * facts). Otherwise, and in lite mode, on a timeout or a model error, the paragraph is the
 * composer's template, so the review never shows a figure the engines didn't give.
 *
 * Runs on [dispatcher] and is cancellable: cancelling the caller stops the model's turn. [model]
 * gives the loaded engine, or `null` in lite mode; loading it counts against [timeout].
 */
class MonthlyReviewWriter(
    private val model: suspend () -> LlmEngine?,
    private val gate: SafetyGate = SafetyGate(),
    private val timeout: Duration = DEFAULT_TIMEOUT,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {

    suspend fun write(review: MonthlyReview): ReviewParagraph {
        if (review.isEmpty) return ReviewParagraph.template(review, ReviewFallback.EMPTY)
        return when (val reply = ask(review)) {
            null -> ReviewParagraph.template(review, ReviewFallback.TIMEOUT)

            Reply.NoModel -> ReviewParagraph.template(review, ReviewFallback.NO_MODEL)

            Reply.Failed -> ReviewParagraph.template(review, ReviewFallback.MODEL_ERROR)

            is Reply.Text -> {
                val text = ReviewChecks.clean(reply.text)
                ReviewChecks.check(text, review, gate)?.let { ReviewParagraph.template(review, it) }
                    ?: ReviewParagraph(text, ReviewSource.MODEL)
            }
        }
    }

    /** The model's reply; `null` when it took longer than [timeout]. */
    @Suppress("TooGenericExceptionCaught") // Any model failure means the template, never a crash.
    private suspend fun ask(review: MonthlyReview): Reply? = try {
        withContext(dispatcher) {
            withTimeoutOrNull(timeout) { rewrite(review)?.let(Reply::Text) ?: Reply.NoModel }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Reply.Failed
    }

    private sealed interface Reply {
        data object NoModel : Reply

        data object Failed : Reply

        data class Text(val text: String) : Reply
    }

    /** The model's reply, or `null` in lite mode. */
    private suspend fun rewrite(review: MonthlyReview): String? {
        val engine = model() ?: return null
        return engine.openSession(SessionOptions(systemPrompt = ReviewPrompt.SYSTEM)).use { session ->
            session.generate(ReviewPrompt.user(review), GenerationOptions(maxOutputTokens = MAX_OUTPUT_TOKENS))
                .fold(StringBuilder()) { text, token -> text.append(token.text) }
                .toString()
        }
    }

    companion object {
        /** The longest paragraph shown. */
        const val MAX_WORDS = 90

        /** Loading the model on a cold start and about 120 tokens on a phone CPU. */
        val DEFAULT_TIMEOUT: Duration = 60.seconds

        /** Room for [MAX_WORDS] words and a little more, so an overlong reply is caught, not cut. */
        private const val MAX_OUTPUT_TOKENS = 200
    }
}

/** The rewrite prompt: the facts as sentences, and the rules the checks enforce. */
internal object ReviewPrompt {

    val SYSTEM: String = """
        You are Valo, a calm money companion. Rewrite the facts you are given as one short paragraph about the user's month, in plain, friendly English.
        Rules:
        - Use only the facts. Copy every amount, percentage, date and name exactly as written.
        - Never add, round, convert or work out a number.
        - Never give advice or suggestions, and never say what the user should do.
        - At most ${MonthlyReviewWriter.MAX_WORDS} words. One paragraph: no list, no heading, no emoji.
        - Reply with the paragraph only.
    """.trimIndent()

    fun user(review: MonthlyReview): String = buildString {
        appendLine("Facts about ${review.monthName}:")
        review.facts.forEach { appendLine("- ${it.sentence}") }
    }.trimEnd()
}
