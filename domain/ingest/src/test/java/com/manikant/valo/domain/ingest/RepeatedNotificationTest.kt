package com.manikant.valo.domain.ingest

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.TestMessages.notification
import com.manikant.valo.domain.ingest.llm.FakeLlmExtractor
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ingest.review.ReviewReason
import com.manikant.valo.domain.ingest.validation.BalanceCheck
import com.manikant.valo.domain.ingest.validation.ExtractionValidator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #243 QA-68: a bank's app posts the same notification twice. The model reads both; the second
 * prints the same balance after the same amount, which is a repeat, not a balance that doesn't
 * add up, so it goes to the ledger (which merges it) instead of to review. Fictional bank.
 */
class RepeatedNotificationTest {

    private fun posted(time: String) = notification(
        "Rs.480.00 debited from A/c XX8744 at Corner Cafe. Avl bal Rs.9,520.00",
        app = "com.example.zenorabank",
        time = time,
    )

    private val model = FakeLlmExtractor {
        LlmExtraction(
            isTxn = true,
            kind = TxnKind.PURCHASE,
            amount = "480.00",
            direction = Direction.DEBIT,
            accountLast4 = "8744",
            merchant = "Corner Cafe",
            refNo = null,
            balance = "9,520.00",
            date = null,
        )
    }

    @Test
    fun `the same notification posted again goes to the ledger, not to review`() = runBlocking {
        val pipeline = IngestPipeline(config = INDIA_CONFIG, llmExtractor = model)
        val first = pipeline.process(posted("13:05:00"))
        val again = pipeline.process(posted("13:05:40"))

        assertTrue(first.toString(), first is IngestResult.Accepted)
        assertTrue(again.toString(), again is IngestResult.Accepted)
        assertEquals(0.8f, (again as IngestResult.Accepted).captured.extraction.confidence)
        assertTrue(pipeline.reviewQueue.pending.isEmpty())
    }

    @Test
    fun `the same amount and balance hours later still doesn't add up`() = runBlocking {
        val pipeline = IngestPipeline(config = INDIA_CONFIG, llmExtractor = model)
        pipeline.process(posted("13:05:00"))
        val later = pipeline.process(posted("16:05:00"))

        assertTrue(later.toString(), later is IngestResult.NeedsReview)
        assertTrue(ReviewReason.BALANCE_DOES_NOT_ADD_UP in (later as IngestResult.NeedsReview).item.reasons)
    }

    @Test
    fun `a repeat is recognised whichever of the two is read first`() {
        val validator = ExtractionValidator(INDIA_CONFIG)
        val newer = posted("13:05:40")
        val older = posted("13:05:00")
        val reading = TestMessages.extraction(
            newer,
            amount = TestMessages.inr(480),
            accountLast4 = "8744",
            merchant = "Corner Cafe",
            balance = TestMessages.inr(9_520),
        )
        validator.record(newer, reading)
        assertEquals(BalanceCheck.REPEAT, validator.validate(older, reading.copy(rawMessageId = older.id)).balance)
    }
}
