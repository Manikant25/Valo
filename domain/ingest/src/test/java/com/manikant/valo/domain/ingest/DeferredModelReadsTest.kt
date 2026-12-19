package com.manikant.valo.domain.ingest

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.TestMessages.inr
import com.manikant.valo.domain.ingest.TestMessages.sms
import com.manikant.valo.domain.ingest.TestMessages.upiDebit
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ingest.review.ReviewReason
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A pipeline built with `deferModel`: templates now, the model's answers later. */
class DeferredModelReadsTest {

    private fun netbanking(amount: String, balance: String, time: String) = sms(
        "Rs.$amount paid from A/c XX9363 to ARJUN MEHTA via NetBanking on 20-Mar-26. Ref 600210721189. " +
            "Avl Bal Rs.$balance",
        sender = "AX-TIDEBK-T",
        time = time,
    )

    private fun answer(amount: String, balance: String?) = LlmExtraction(
        isTxn = true,
        kind = TxnKind.INTERNAL_TRANSFER,
        amount = amount,
        direction = Direction.DEBIT,
        accountLast4 = "9363",
        merchant = "ARJUN MEHTA",
        refNo = "600210721189",
        balance = balance,
        date = "20-Mar-26",
    )

    @Test
    fun `templates read at once, and what they can't read waits for the model, newest first`() = runBlocking {
        val pipeline = IngestPipeline(config = INDIA_CONFIG, deferModel = true)
        val template = pipeline.process(sms(upiDebit("292.00", "46536.97"))) as IngestResult.Accepted
        assertEquals(ParsedBy.TEMPLATE, template.captured.extraction.parsedBy)

        val older = netbanking("35000.00", "61500.00", "09:00:00")
        val newer = netbanking("1000.00", "60500.00", "10:00:00")
        val waiting = pipeline.process(older) as IngestResult.NeedsReview
        pipeline.process(newer)
        assertEquals(setOf(ReviewReason.NO_PARSER), waiting.item.reasons)
        assertEquals(listOf(newer.id, older.id), pipeline.awaitingModel())
        assertEquals(older, pipeline.modelRequest(older.id)!!.message)
    }

    @Test
    fun `a valid answer reaches the ledger, and a balance that follows raises its confidence`() = runBlocking {
        val pipeline = IngestPipeline(config = INDIA_CONFIG, deferModel = true)
        val first = netbanking("35000.00", "61500.00", "09:00:00")
        val second = netbanking("1000.00", "60500.00", "10:00:00")
        pipeline.process(first)
        pipeline.process(second)

        val accepted = pipeline.applyModelAnswer(first.id, answer("35000.00", "61500.00")) as IngestResult.Accepted
        assertEquals(ParsedBy.LLM to 0.8f, accepted.captured.extraction.let { it.parsedBy to it.confidence })
        assertEquals(inr(35000), accepted.captured.extraction.amount)
        val chained = pipeline.applyModelAnswer(second.id, answer("1000.00", "60500.00")) as IngestResult.Accepted
        assertEquals(0.9f, chained.captured.extraction.confidence)

        assertTrue(pipeline.reviewQueue.pending.isEmpty())
        assertTrue(pipeline.awaitingModel().isEmpty())
        assertNull(pipeline.applyModelAnswer(first.id, answer("35000.00", "61500.00")))
    }

    @Test
    fun `a hallucinated amount is rejected by the validator`() = runBlocking {
        val pipeline = IngestPipeline(config = INDIA_CONFIG, deferModel = true)
        val message = netbanking("35000.00", "61500.00", "09:00:00")
        pipeline.process(message)
        val review = pipeline.applyModelAnswer(message.id, answer("53000.00", "61500.00")) as IngestResult.NeedsReview
        assertEquals(setOf(ReviewReason.AMOUNT_NOT_IN_TEXT), review.item.reasons)
        assertEquals(inr(53000), review.item.proposal!!.amount)
        assertEquals(listOf(message.id), pipeline.reviewQueue.pending.map { it.id })
        assertTrue(pipeline.awaitingModel().isEmpty())
    }

    @Test
    fun `no answer leaves the message in review, and it isn't asked again`() = runBlocking {
        val pipeline = IngestPipeline(config = INDIA_CONFIG, deferModel = true)
        val message = netbanking("35000.00", "61500.00", "09:00:00")
        pipeline.process(message)
        val review = pipeline.applyModelAnswer(message.id, null) as IngestResult.NeedsReview
        assertEquals(setOf(ReviewReason.MODEL_NO_ANSWER), review.item.reasons)
        assertTrue(pipeline.awaitingModel().isEmpty())
    }

    @Test
    fun `an unclassified message the model calls noise is dropped, and one it reads is accepted`() = runBlocking {
        val body = "A/C X1561 debited by 332.0 on date 20Jan26 trf to BHOOKH EXPRESS Refno 602020876726"
        val pipeline = IngestPipeline(config = INDIA_CONFIG, deferModel = true)
        val noise = sms(body, time = "09:00:00")
        val read = sms(body.replace("602020876726", "602020876727"), time = "10:00:00")
        pipeline.process(noise)
        pipeline.process(read)
        assertEquals(listOf(read.id, noise.id), pipeline.awaitingModel())

        val notTxn = LlmExtraction(false, null, null, null, null, null, null, null, null)
        val dropped = pipeline.applyModelAnswer(noise.id, notTxn) as IngestResult.Dropped
        assertEquals("llm", dropped.classification.rule)

        val reading = LlmExtraction(
            isTxn = true,
            kind = TxnKind.PURCHASE,
            amount = "332.0",
            direction = Direction.DEBIT,
            accountLast4 = "1561",
            merchant = "BHOOKH EXPRESS",
            refNo = "602020876727",
            balance = null,
            date = "20Jan26",
        )
        val accepted = pipeline.applyModelAnswer(read.id, reading) as IngestResult.Accepted
        assertEquals(MessageClass.TRANSACTION, accepted.classification.messageClass)
        assertEquals(inr(332), accepted.captured.extraction.amount)
    }

    @Test
    fun `a message the user settles meanwhile is no longer read by the model`() = runBlocking {
        val pipeline = IngestPipeline(config = INDIA_CONFIG, deferModel = true)
        val message = netbanking("35000.00", "61500.00", "09:00:00")
        pipeline.process(message)
        pipeline.dismiss(message.id)
        assertTrue(pipeline.awaitingModel().isEmpty())
        assertNull(pipeline.modelRequest(message.id))
        assertNull(pipeline.applyModelAnswer(message.id, answer("35000.00", "61500.00")))
    }

    @Test
    fun `without deferModel nothing waits, the message is the user's`() = runBlocking {
        val pipeline = IngestPipeline(INDIA_CONFIG)
        pipeline.process(netbanking("35000.00", "61500.00", "09:00:00"))
        assertTrue(pipeline.awaitingModel().isEmpty())
    }
}
