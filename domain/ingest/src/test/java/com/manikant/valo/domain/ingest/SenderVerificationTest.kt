package com.manikant.valo.domain.ingest

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.TestMessages.DAY
import com.manikant.valo.domain.ingest.TestMessages.extraction
import com.manikant.valo.domain.ingest.TestMessages.inr
import com.manikant.valo.domain.ingest.TestMessages.sms
import com.manikant.valo.domain.ingest.TestMessages.upiDebit
import com.manikant.valo.domain.ingest.llm.FakeLlmExtractor
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ingest.review.ReviewReason
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spoofed SMS senders (threat model A5): a message in a known bank format from a sender the pack
 * doesn't expect waits for the user instead of counting. Every sender and message is synthetic.
 */
class SenderVerificationTest {

    private fun spoofed(amount: String, ref: String, sender: String = SPOOFER, time: String = "13:26:40") =
        sms(upiDebit(amount, "46536.97", ref = ref), sender = sender, time = time)

    @Test
    fun `the right template from a spoofed sender goes to review with its reading`() = runBlocking {
        // A bare ID without the scheme's shape, a promotional header, another bank's header, an email-style sender.
        listOf(SPOOFER, "VM-ZENBNK-P", "ZENORA", "alerts@zenora.example").forEachIndexed { index, sender ->
            val pipeline = IngestPipeline(INDIA_CONFIG)
            val result = pipeline.process(spoofed("292.00", "60791312838$index", sender))
            val review = result as IngestResult.NeedsReview
            assertEquals(sender, setOf(ReviewReason.UNEXPECTED_SENDER), review.item.reasons)
            val proposal = review.item.proposal
            assertEquals(sender, ParsedBy.TEMPLATE to inr(292), proposal?.parsedBy to proposal?.amount)
        }
    }

    @Test
    fun `from a phone number, the same alert with its call-back number is already a scam`() = runBlocking {
        val result = IngestPipeline(INDIA_CONFIG).process(spoofed("292.00", "607913128383", "+447700900123"))
        assertTrue((result as IngestResult.Dropped).isScam)
    }

    @Test
    fun `the same template from a registered sender counts as before`() = runBlocking {
        val pipeline = IngestPipeline(INDIA_CONFIG)
        // Upper case as most phones show it, and a code registered in mixed case, as some real ones are.
        listOf("VM-ZENBNK-T", "AD-ZENBNK-S", "JD-ZENBNK", "AX-ZenBnk", "VK-ZenBnk-T").forEachIndexed { index, sender ->
            val message = spoofed("292.00", "60791312838$index", sender, time = "13:2$index:00")
            assertTrue(sender, pipeline.process(message) is IngestResult.Accepted)
        }
        assertTrue(pipeline.reviewQueue.pending.isEmpty())
    }

    @Test
    fun `the model never overrules an unexpected sender`() = runBlocking {
        val llm = FakeLlmExtractor {
            LlmExtraction(true, TxnKind.PURCHASE, "292.00", Direction.DEBIT, null, null, null, null, null)
        }
        val pipeline = IngestPipeline(INDIA_CONFIG, llmExtractor = llm)
        val review = pipeline.process(spoofed("292.00", "607913128383")) as IngestResult.NeedsReview
        assertTrue(ReviewReason.UNEXPECTED_SENDER in review.item.reasons)
        assertTrue(llm.requests.isEmpty())
    }

    @Test
    fun `a deferred backfill doesn't queue an unexpected sender for the model`() = runBlocking {
        val pipeline = IngestPipeline(INDIA_CONFIG, deferModel = true)
        assertTrue(pipeline.process(spoofed("292.00", "607913128383")) is IngestResult.NeedsReview)
        assertEquals(emptyList<String>(), pipeline.awaitingModel())
    }

    @Test
    fun `confirming once counts the message but remembers nothing`() = runBlocking {
        val pipeline = IngestPipeline(INDIA_CONFIG)
        val first = pipeline.process(spoofed("292.00", "607913128383")) as IngestResult.NeedsReview
        val confirmation = pipeline.confirm(first.item.id)
        assertEquals(inr(292) to 1f, confirmation.captured.extraction.let { it.amount to it.confidence })
        assertNull(confirmation.learned)
        val next = pipeline.process(spoofed("120.00", "607913128384", time = "14:00:00"))
        assertTrue((next as IngestResult.NeedsReview).item.reasons.contains(ReviewReason.UNEXPECTED_SENDER))
    }

    @Test
    fun `an edited confirmation of an unexpected sender remembers nothing either`() = runBlocking {
        val pipeline = IngestPipeline(INDIA_CONFIG)
        val first = pipeline.process(spoofed("292.00", "607913128383")) as IngestResult.NeedsReview
        val corrected = first.item.proposal!!.copy(merchant = "Tiffin Trail")
        assertNull(pipeline.confirm(first.item.id, corrected).learned)
    }

    @Test
    fun `remembering the sender trusts it for that format from then on`() = runBlocking {
        val pipeline = IngestPipeline(INDIA_CONFIG)
        val first = pipeline.process(spoofed("292.00", "607913128383")) as IngestResult.NeedsReview
        val confirmation = pipeline.confirm(first.item.id, rememberSender = true)
        assertNotNull(confirmation.learned)

        val next = pipeline.process(spoofed("120.00", "607913128384", time = "14:00:00")) as IngestResult.Accepted
        assertEquals(ParsedBy.LEARNED_TEMPLATE, next.captured.extraction.parsedBy)
        assertEquals(inr(120), next.captured.extraction.amount)

        val other = pipeline.process(spoofed("80.00", "607913128385", sender = "ZENORA", time = "15:00:00"))
        assertTrue((other as IngestResult.NeedsReview).item.reasons.contains(ReviewReason.UNEXPECTED_SENDER))
    }

    @Test
    fun `a card statement from an unexpected sender is no notice`() = runBlocking {
        val text = "Kestrel Bank Credit Card XX2376 statement generated. Total Amt Due: Rs.28,373.51. " +
            "Min Amt Due: Rs.1,418.67. Payment Due Date: 09-APR-26. Pay on time to avoid charges."
        val pipeline = IngestPipeline(INDIA_CONFIG)
        assertTrue(pipeline.process(sms(text, sender = "CP-KSTRBK-S")) is IngestResult.Notice)
        assertTrue(pipeline.process(sms(text, sender = "CP-KSTRBK-P", time = "14:00:00")) is IngestResult.Dropped)
    }

    @Test
    fun `with no pack, a format the user teaches from any sender keeps working`() = runBlocking {
        // With no pack no message is a certain transaction; the model's classifier says which are.
        val pipeline = IngestPipeline(
            IngestConfig(regions = ActiveRegions.NONE),
            llmClassifier = { MessageClass.TRANSACTION },
        )
        val body = { amount: String, ref: String -> "Your account 4410 was debited 1,$amount on 20/03/2026 ref $ref" }
        val first = sms(body("250.00", "A77100"), sender = SHORT_CODE)
        val review = pipeline.process(first) as IngestResult.NeedsReview
        assertEquals(setOf(ReviewReason.NO_PARSER), review.item.reasons)
        val truth = extraction(
            first,
            amount = inr(1250),
            kind = TxnKind.PURCHASE,
            accountLast4 = "4410",
            refNo = "A77100",
            date = DAY,
        )
        assertNotNull(pipeline.confirm(review.item.id, truth).learned)
        val next = pipeline.process(sms(body("100.00", "A77101"), sender = SHORT_CODE, time = "14:00:00"))
        assertEquals(ParsedBy.LEARNED_TEMPLATE, (next as IngestResult.Accepted).captured.extraction.parsedBy)
    }

    private companion object {
        /** The bank's code without the region's header shape, as a spoofed international SMS shows it. */
        const val SPOOFER = "ZENBNK"

        /** A made-up bank short code, as banks in many countries send from. */
        const val SHORT_CODE = "72001"
    }
}
