package com.manikant.valo.domain.ingest.validation

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.INDIA
import com.manikant.valo.domain.ingest.INDIA_CONFIG
import com.manikant.valo.domain.ingest.TestMessages.DAY
import com.manikant.valo.domain.ingest.TestMessages.extraction
import com.manikant.valo.domain.ingest.TestMessages.inr
import com.manikant.valo.domain.ingest.TestMessages.sms
import com.manikant.valo.domain.ingest.TestMessages.upiDebit
import com.manikant.valo.domain.ingest.review.ReviewReason
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractionValidatorTest {

    private val first = sms(upiDebit("292.00", "46,536.97", ref = "607913128383"), time = "10:00:00")
    private val second = sms(upiDebit("536.97", "46,000.00", ref = "607913128384"), time = "11:00:00")

    private fun reading(
        message: RawMessage,
        amount: Long,
        paise: Long,
        balance: Long,
        ref: String,
        confidence: Float = 0.8f,
    ) = extraction(
        message,
        amount = inr(amount, paise),
        accountLast4 = "8744",
        merchant = "tiffintrail.pay@zenora",
        refNo = ref,
        balance = inr(balance),
        date = DAY,
        confidence = confidence,
    )

    @Test
    fun `a reading whose values are all printed passes`() {
        val validation = ExtractionValidator(INDIA_CONFIG).validate(
            first,
            reading(first, 292, 0, 0, "607913128383").copy(balance = inr(46536, 97)),
        )
        assertTrue(validation.reasons.toString(), validation.accepted)
        assertEquals(BalanceCheck.UNCHECKED, validation.balance)
    }

    @Test
    fun `values the text doesn't print are rejected`() {
        val invented = reading(first, 299, 0, 46536, "607913128399").copy(
            date = LocalDate(2026, 3, 19),
            accountLast4 = "1234",
            merchant = "QUICKMART",
        )
        val reasons = ExtractionValidator(INDIA_CONFIG).validate(first, invented).reasons
        assertEquals(
            setOf(
                ReviewReason.AMOUNT_NOT_IN_TEXT,
                ReviewReason.DATE_NOT_IN_TEXT,
                ReviewReason.BALANCE_NOT_IN_TEXT,
                ReviewReason.ACCOUNT_NOT_IN_TEXT,
                ReviewReason.MERCHANT_NOT_IN_TEXT,
                ReviewReason.REFERENCE_NOT_IN_TEXT,
            ),
            reasons,
        )
    }

    @Test
    fun `running balances must add up across messages for the account`() {
        val validator = ExtractionValidator(INDIA_CONFIG)
        validator.record(first, reading(first, 292, 0, 0, "607913128383").copy(balance = inr(46536, 97)))
        val credit = sms(
            "ZENORA: A/c XX8744 credited with INR 1,000.00 on 20-Mar-26 by UPI from RAVI KUMAR. Ref 607913128386. " +
                "Avl Bal INR 47,536.97",
            time = "11:30:00",
        )
        val good = extraction(
            credit,
            amount = inr(1000),
            direction = Direction.CREDIT,
            kind = TxnKind.INCOME,
            accountLast4 = "8744",
            balance = inr(47536, 97),
            date = DAY,
        )
        assertEquals(BalanceCheck.CONFIRMED, validator.validate(credit, good).balance)

        // The model swapped amount and balance: both are printed, but 46,536.97 + 47,536.97 ≠ 1,000.
        val broken = validator.validate(credit, good.copy(amount = inr(47536, 97), balance = inr(1000)))
        assertEquals(BalanceCheck.BROKEN, broken.balance)
        assertEquals(setOf(ReviewReason.LOW_CONFIDENCE, ReviewReason.BALANCE_DOES_NOT_ADD_UP), broken.reasons)
        assertEquals(0.7f, broken.extraction.confidence)
    }

    @Test
    fun `a break alone doesn't reject a template's reading`() {
        val validator = ExtractionValidator(INDIA_CONFIG)
        validator.record(first, reading(first, 292, 0, 0, "607913128383").copy(balance = inr(46536, 97)))
        // A message in between never arrived: 46,536.97 − 100 ≠ 46,000.
        val afterGap = sms(upiDebit("100.00", "46,000.00", ref = "607913128385"), time = "12:00:00")
        val template = reading(
            afterGap,
            100,
            0,
            46000,
            "607913128385",
            confidence = 0.95f,
        ).copy(parsedBy = ParsedBy.TEMPLATE)
        val validation = validator.validate(afterGap, template)
        assertEquals(BalanceCheck.BROKEN, validation.balance)
        assertTrue(validation.accepted)
        assertEquals(0.85f, validation.extraction.confidence)
    }

    @Test
    fun `neighbours are found by arrival time, so a backfill can go newest first`() {
        val validator = ExtractionValidator(INDIA_CONFIG)
        validator.record(second, reading(second, 536, 97, 46000, "607913128384"))
        val earlier = reading(first, 292, 0, 0, "607913128383").copy(balance = inr(46536, 97))
        assertEquals(BalanceCheck.BALANCE_ONLY, validator.validate(first, earlier).balance)
    }
}

class BalanceChainsTest {

    @Test
    fun `accounts are kept apart by sender and digits`() {
        val chains = BalanceChains(INDIA)
        val a = sms(upiDebit("292.00", "46,536.97"), time = "10:00:00")
        chains.record(a, extraction(a, amount = inr(292), accountLast4 = "8744", balance = inr(46536, 97)))
        val b = sms(upiDebit("100.00", "46,436.97"), sender = "VM-TIDEBK-T", time = "11:00:00")
        assertEquals(
            BalanceCheck.UNCHECKED,
            chains.check(b, extraction(b, amount = inr(100), accountLast4 = "8744", balance = inr(46436, 97))),
        )
        val c = sms(upiDebit("100.00", "46,436.97"), time = "11:00:00")
        assertEquals(
            BalanceCheck.CONFIRMED,
            chains.check(c, extraction(c, amount = inr(100), accountLast4 = "8744", balance = inr(46436, 97))),
        )
    }
}
