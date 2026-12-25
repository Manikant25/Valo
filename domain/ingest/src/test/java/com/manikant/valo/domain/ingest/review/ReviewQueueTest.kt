package com.manikant.valo.domain.ingest.review

import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.domain.ingest.INDIA_CURRENCIES
import com.manikant.valo.domain.ingest.TestMessages.DAY
import com.manikant.valo.domain.ingest.TestMessages.extraction
import com.manikant.valo.domain.ingest.TestMessages.inr
import com.manikant.valo.domain.ingest.TestMessages.sms
import com.manikant.valo.domain.ingest.TestMessages.upiDebit
import com.manikant.valo.domain.ingest.learned.LearnedTemplates
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewQueueTest {

    private val zone = TimeZone.of("Asia/Kolkata")
    private val message = sms(upiDebit("292.00", "46536.97"), sender = "AX-NEWBNK-T")
    private val proposal = extraction(
        message,
        amount = inr(292),
        accountLast4 = "8744",
        merchant = "tiffintrail.pay@zenora",
        refNo = "607913128383",
        balance = inr(46536, 97),
        date = DAY,
        confidence = 0.7f,
    )

    @Test
    fun `confirming a proposal accepts it at full confidence and teaches the format`() {
        val learned = LearnedTemplates(currencies = INDIA_CURRENCIES)
        val queue = ReviewQueue(learned, zone)
        queue.add(ReviewItem(message, proposal, setOf(ReviewReason.LOW_CONFIDENCE)))
        val confirmation = queue.confirm(message.id)
        assertEquals(ParsedBy.LLM to 1f, confirmation.captured.extraction.let { it.parsedBy to it.confidence })
        assertEquals(learned.all.single(), confirmation.learned)
        assertTrue(queue.pending.isEmpty())
    }

    @Test
    fun `a correction is the user's reading`() {
        val queue = ReviewQueue(LearnedTemplates(currencies = INDIA_CURRENCIES), zone)
        queue.add(ReviewItem(message, null, setOf(ReviewReason.NO_PARSER)))
        assertThrows(IllegalArgumentException::class.java) { queue.confirm(message.id) }
        val confirmation = queue.confirm(message.id, proposal.copy(rawMessageId = "other"))
        assertEquals(
            message.id to ParsedBy.USER,
            confirmation.captured.extraction.let {
                it.rawMessageId to it.parsedBy
            },
        )
    }

    @Test
    fun `confirming a learned template's reading counts a verification, a built-in one teaches nothing`() {
        val learned = LearnedTemplates(currencies = INDIA_CURRENCIES)
        val template = learned.learn(message, proposal, DAY)!!
        val queue = ReviewQueue(learned, zone)
        queue.add(ReviewItem(message, proposal.copy(parsedBy = ParsedBy.LEARNED_TEMPLATE), emptySet(), template.id))
        assertEquals(2, queue.confirm(message.id).learned!!.verifiedCount)

        queue.add(ReviewItem(message, proposal.copy(parsedBy = ParsedBy.TEMPLATE), setOf(ReviewReason.LOW_CONFIDENCE)))
        assertNull(queue.confirm(message.id).learned)
    }

    @Test
    fun `dismissing removes the item, oldest items come first`() {
        val queue = ReviewQueue(LearnedTemplates(currencies = INDIA_CURRENCIES), zone)
        val later = sms("something else", time = "23:00:00")
        queue.add(ReviewItem(later, null, setOf(ReviewReason.UNCLASSIFIED)))
        queue.add(ReviewItem(message, null, setOf(ReviewReason.NO_PARSER)))
        assertEquals(listOf(message.id, later.id), queue.pending.map { it.id })
        queue.dismiss(later.id)
        assertEquals(listOf(message.id), queue.pending.map { it.id })
    }
}
