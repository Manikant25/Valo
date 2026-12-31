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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IngestPipelineTest {

    /** A format no built-in template knows (`bank_netbanking_payment` in the catalogue). */
    private fun netbanking(amount: String, ref: String, balance: String, time: String = "10:04:00") = sms(
        "Rs.$amount paid from A/c XX9363 to ARJUN MEHTA via NetBanking on 20-Mar-26. Ref $ref. " +
            "Avl Bal Rs.$balance",
        sender = "AX-TIDEBK-T",
        time = time,
    )

    private fun answer(amount: String?, balance: String?, ref: String = "600210721189") = LlmExtraction(
        isTxn = true,
        kind = TxnKind.INTERNAL_TRANSFER,
        amount = amount,
        direction = Direction.DEBIT,
        accountLast4 = "9363",
        merchant = "ARJUN MEHTA",
        refNo = ref,
        balance = balance,
        date = "20-Mar-26",
    )

    @Test
    fun `a template reading goes to the ledger, and the same message twice is a duplicate`() = runBlocking {
        val pipeline = IngestPipeline(INDIA_CONFIG)
        val message = sms(upiDebit("292.00", "46536.97"))
        val accepted = pipeline.process(message) as IngestResult.Accepted
        assertEquals(ParsedBy.TEMPLATE, accepted.captured.extraction.parsedBy)
        assertEquals(0.95f, accepted.captured.extraction.confidence)
        assertTrue(pipeline.process(message) is IngestResult.Duplicate)
        assertTrue(
            IngestPipeline(
                config = INDIA_CONFIG,
                processedIds = listOf(message.id),
            ).process(message) is IngestResult.Duplicate,
        )
    }

    @Test
    fun `noise is dropped and scams flagged`() = runBlocking {
        val pipeline = IngestPipeline(INDIA_CONFIG)
        val otp = pipeline.process(sms("482913 is your OTP to log in to Zenora Bank NetBanking. Do not share it."))
        assertEquals(MessageClass.OTP, (otp as IngestResult.Dropped).classification.messageClass)
        val scamText = "Rs.4,999 credited to your account by mistake. Return it to +91 5569267112 now."
        val scam = pipeline.process(sms(scamText, "+915546407684"))
        assertTrue((scam as IngestResult.Dropped).isScam)
    }

    @Test
    fun `without a model, an unknown format waits for review, and confirming it teaches a template`() = runBlocking {
        val pipeline = IngestPipeline(INDIA_CONFIG)
        val first = netbanking("35000.00", "600210721189", "61500.00")
        val review = pipeline.process(first) as IngestResult.NeedsReview
        assertEquals(setOf(ReviewReason.NO_PARSER), review.item.reasons)

        val truth = extraction(
            first,
            amount = inr(35000),
            kind = TxnKind.INTERNAL_TRANSFER,
            accountLast4 = "9363",
            merchant = "ARJUN MEHTA",
            refNo = "600210721189",
            balance = inr(61500),
            date = DAY,
        )
        val confirmation = pipeline.confirm(review.item.id, truth)
        assertEquals(ParsedBy.USER to 1f, confirmation.captured.extraction.let { it.parsedBy to it.confidence })
        assertNotNull(confirmation.learned)
        assertTrue(pipeline.reviewQueue.pending.isEmpty())

        val nextMessage = netbanking("1500.00", "600210721190", "60000.00", "11:00:00")
        val next = pipeline.process(nextMessage) as IngestResult.Accepted
        assertEquals(ParsedBy.LEARNED_TEMPLATE, next.captured.extraction.parsedBy)
        assertEquals(inr(1500), next.captured.extraction.amount)
    }

    @Test
    fun `the model reads unknown formats, with same-sender examples once one is confirmed`() = runBlocking {
        val llm = FakeLlmExtractor { request ->
            val ref = Regex("""Ref (\d+)""").find(request.message.body)!!.groupValues[1]
            answer(amount = "35000.00", balance = "61500.00", ref = ref)
        }
        val pipeline = IngestPipeline(config = INDIA_CONFIG, llmExtractor = llm)
        val first = pipeline.process(netbanking("35000.00", "600210721189", "61500.00")) as IngestResult.Accepted
        assertEquals(ParsedBy.LLM to 0.8f, first.captured.extraction.let { it.parsedBy to it.confidence })
        // The model said INTERNAL_TRANSFER; whether ARJUN MEHTA is the user is the ledger's to find (ModelKinds).
        assertEquals(TxnKind.PURCHASE, first.captured.extraction.kind)
        assertEquals(emptyList<Any>(), llm.requests.single().examples)
    }

    @Test
    fun `a model's invented or misread values go to review with the reasons`() = runBlocking {
        val invented =
            IngestPipeline(config = INDIA_CONFIG, llmExtractor = FakeLlmExtractor { answer("36000.00", "61500.00") })
        val review = invented.process(netbanking("35000.00", "600210721189", "61500.00")) as IngestResult.NeedsReview
        assertEquals(setOf(ReviewReason.AMOUNT_NOT_IN_TEXT), review.item.reasons)
        assertEquals(inr(36000), review.item.proposal!!.amount)

        val unreadable =
            IngestPipeline(
                config = INDIA_CONFIG,
                llmExtractor = FakeLlmExtractor {
                    answer(amount = "35,0000", balance = null)
                },
            )
        val second = unreadable.process(netbanking("35000.00", "600210721189", "61500.00")) as IngestResult.NeedsReview
        assertEquals(setOf(ReviewReason.UNREADABLE_EXTRACTION), second.item.reasons)

        val notTxn =
            IngestPipeline(
                config = INDIA_CONFIG,
                llmExtractor = FakeLlmExtractor {
                    answer(null, null).copy(isTxn = false)
                },
            )
        val third = notTxn.process(netbanking("35000.00", "600210721189", "61500.00")) as IngestResult.NeedsReview
        assertEquals(setOf(ReviewReason.EXTRACTOR_SAYS_NOT_TRANSACTION), third.item.reasons)
    }

    @Test
    fun `confirmed examples are handed to the model for the same sender`() = runBlocking {
        val llm = FakeLlmExtractor { null }
        val pipeline = IngestPipeline(config = INDIA_CONFIG, llmExtractor = llm)
        val first = netbanking("35000.00", "600210721189", "61500.00")
        val item = (pipeline.process(first) as IngestResult.NeedsReview).item
        pipeline.confirm(
            item.id,
            extraction(
                first,
                amount = inr(35000),
                accountLast4 = "9363",
                merchant = "ARJUN MEHTA",
                refNo = "600210721189",
                balance = inr(61500),
                date = DAY,
            ),
        )
        // Same sender, a different format: the learned template doesn't match, so the model is asked.
        pipeline.process(sms("NEFT: Rs.100.00 sent from A/c XX9363 to RAVI KUMAR. Ref 7.", "AX-TIDEBK-T", "12:00:00"))
        val example = llm.requests.last().examples.single()
        assertEquals(first.body to "35000.00", example.text to example.answer.amount)
        assertEquals("61500.00" to "20-Mar-26", example.answer.balance to example.answer.date)
    }

    @Test
    fun `a model classifies what no rule knows, and a flagged unknown goes to review without one`() = runBlocking {
        val body = "A/C X1561 debited by 332.0 on date 20Jan26 trf to BHOOKH EXPRESS Refno 602020876726"
        val noModel = IngestPipeline(INDIA_CONFIG).process(sms(body)) as IngestResult.NeedsReview
        assertEquals(setOf(ReviewReason.UNCLASSIFIED), noModel.item.reasons)
        val withModel = IngestPipeline(config = INDIA_CONFIG, llmClassifier = { MessageClass.PROMO }).process(sms(body))
        assertEquals("llm", (withModel as IngestResult.Dropped).classification.rule)
    }

    @Test
    fun `statement and AutoPay messages become notices`() = runBlocking {
        val notice = IngestPipeline(INDIA_CONFIG).process(
            sms(
                "Reminder: Rs.199.00 will be debited from your Zenora Bank A/c XX8744 on 21/03/26 " +
                    "towards STREAMLY under " +
                    "AutoPay mandate ZENB9315665609295588. To stop, use your PayKite app. -ZENORA",
                sender = "JM-ZENBNK-S",
            ),
        ) as IngestResult.Notice
        val debit = notice.notice as MessageNotice.UpcomingMandateDebit
        assertEquals(inr(199) to "STREAMLY", debit.amount to debit.payee)
    }

    @Test
    fun `a failure the text states wins over the reading, and a conflicting direction needs the user`() = runBlocking {
        val body = "Txn of Rs.35000.00 to ARJUN MEHTA from A/c XX9363 failed on 20-03-26. Ref 600210721189."
        val failed = IngestPipeline(
            config = INDIA_CONFIG,
            llmExtractor = FakeLlmExtractor {
                answer("35000.00", null)
            },
        ).process(sms(body))
        assertEquals(TxnKind.FAILED, (failed as IngestResult.Accepted).captured.extraction.kind)
        val credit = answer("35000.00", null).copy(direction = Direction.CREDIT)
        val conflict = IngestPipeline(config = INDIA_CONFIG, llmExtractor = FakeLlmExtractor { credit })
        val review = conflict.process(sms(body)) as IngestResult.NeedsReview
        assertEquals(setOf(ReviewReason.OUTCOME_CONFLICT), review.item.reasons)
    }
}
