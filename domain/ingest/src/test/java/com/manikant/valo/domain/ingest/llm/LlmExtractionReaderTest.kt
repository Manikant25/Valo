package com.manikant.valo.domain.ingest.llm

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.INDIA
import com.manikant.valo.domain.ingest.INDIA_CURRENCIES
import com.manikant.valo.domain.ingest.TestMessages.DAY
import com.manikant.valo.domain.ingest.TestMessages.inr
import com.manikant.valo.domain.ingest.TestMessages.sms
import com.manikant.valo.domain.ingest.TestMessages.upiDebit
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class LlmExtractionReaderTest {

    private val message = sms(upiDebit("1,292.50", "46,536.97"))
    private val answer = LlmExtraction(
        isTxn = true,
        kind = null,
        amount = "1,292.50",
        direction = Direction.DEBIT,
        accountLast4 = "XX8744",
        merchant = " tiffintrail.pay@zenora ",
        refNo = "607913128383",
        balance = "46,536.97",
        date = "20-03-26",
    )

    private fun read(answer: LlmExtraction) = LlmExtractionReader.read(message, answer, DAY, 0.8f, INDIA_CURRENCIES)

    @Test
    fun `printed values become money, a date and four digits`() {
        val read = (read(answer) as LlmExtractionReader.Result.Read).extraction
        assertEquals(inr(1292, 50) to inr(46536, 97), read.amount to read.balance)
        assertEquals(LocalDate(2026, 3, 20), read.date)
        assertEquals("8744" to "tiffintrail.pay@zenora", read.accountLast4 to read.merchant)
        assertEquals(TxnKind.PURCHASE to ParsedBy.LLM, read.kind to read.parsedBy)
    }

    @Test
    fun `nothing is repaired`() {
        assertEquals(LlmExtractionReader.Result.Unreadable("amount"), read(answer.copy(amount = "1.292,50")))
        assertEquals(LlmExtractionReader.Result.Unreadable("date"), read(answer.copy(date = "yesterday")))
        assertEquals(LlmExtractionReader.Result.Unreadable("account_last4"), read(answer.copy(accountLast4 = "X87")))
        assertEquals(LlmExtractionReader.Result.Unreadable("direction"), read(answer.copy(direction = null)))
        assertEquals(LlmExtractionReader.Result.NotTransaction, read(answer.copy(isTxn = false)))
    }

    @Test
    fun `a confirmed reading prints back as a few-shot answer`() {
        val read = (read(answer) as LlmExtractionReader.Result.Read).extraction
        val printed = LlmExtractionReader.printed(message.body, read, DAY, INDIA.gluedAmountMarkers)!!
        assertEquals(listOf("1,292.50", "46,536.97", "20-03-26"), listOf(printed.amount, printed.balance, printed.date))
    }
}
