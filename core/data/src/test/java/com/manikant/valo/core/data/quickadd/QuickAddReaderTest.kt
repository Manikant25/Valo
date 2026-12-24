package com.manikant.valo.core.data.quickadd

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.money.HomeCurrencySource
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * The reader on transcripts shaped like an on-device recognizer's output: no punctuation, odd
 * capitals, digits for amounts, sometimes a currency word or symbol. All synthetic.
 */
class QuickAddReaderTest {

    private val now = Instant.parse("2026-12-24T09:30:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }
    private val utc = TimeZone.UTC
    private val today = LocalDate(2026, 12, 24)

    private fun reader(currency: Currency) =
        ParserQuickAddReader(homeCurrency = HomeCurrencySource { currency }, clock = clock, timeZone = { utc })

    private suspend fun read(text: String, currency: Currency = Currency.USD) =
        checkNotNull(reader(currency).read(text)) { "no draft for: $text" }

    @Test
    fun `reads a spoken cash spend without punctuation`() = runTest {
        val draft = read("paid 500 to Sam for lunch cash")

        assertEquals(Money.ofMajor(500, Currency.USD), draft.transaction.amount)
        assertEquals(Direction.DEBIT, draft.transaction.direction)
        assertEquals("Sam", draft.counterparty)
        assertEquals("lunch", draft.purpose)
        assertEquals(InstrumentType.CASH, draft.paidWith)
        assertEquals(today, draft.transaction.date)
        assertFalse(draft.needsCheck)
    }

    @Test
    fun `amounts are in the home currency`() = runTest {
        val draft = read("Spent 12.50 on coffee", Currency.EUR)

        assertEquals(Money(1_250, Currency.EUR), draft.transaction.amount)
        assertEquals("coffee", draft.purpose)
    }

    @Test
    fun `reads money coming in, said yesterday`() = runTest {
        val draft = read("Got 2000 from Alex yesterday")

        assertEquals(Direction.CREDIT, draft.transaction.direction)
        assertEquals(TxnKind.INCOME, draft.transaction.kind)
        assertEquals("Alex", draft.counterparty)
        assertEquals(LocalDate(2026, 12, 23), draft.transaction.date)
    }

    @Test
    fun `reads capitals the recognizer adds`() = runTest {
        val draft = read("Paid 1,200 Rent")

        assertEquals(Money.ofMajor(1_200, Currency.USD), draft.transaction.amount)
        assertEquals("Rent", draft.purpose)
    }

    @Test
    fun `reads a currency word or symbol the recognizer writes`() = runTest {
        assertEquals(Money.ofMajor(450, Currency.INR), read("gave 450 rupees to Sam", Currency.INR).transaction.amount)
        assertEquals(Money.ofMajor(80, Currency.INR), read("₹80 for tea", Currency.INR).transaction.amount)
    }

    @Test
    fun `a sentence without a verb asks to be checked`() = runTest {
        val draft = read("lunch 300")

        assertEquals(Direction.DEBIT, draft.transaction.direction)
        assertTrue(draft.needsCheck)
    }

    @Test
    fun `keeps the sentence as a quick-add message for the ingest path`() = runTest {
        val draft = read("paid 40 for parking")

        assertEquals(SourceType.QUICK_ADD, draft.message.sourceType)
        assertEquals("paid 40 for parking", draft.message.body)
        assertEquals(now, draft.message.receivedAt)
        assertEquals(draft.message.id, draft.transaction.rawMessageId)
    }

    @Test
    fun `amounts said in words are not read yet`() = runTest {
        // Recognizers usually write digits; "five hundred" leaves the amount to the user.
        assertNull(reader(Currency.USD).read("paid five hundred to Sam"))
        assertNull(reader(Currency.USD).read("lunch with Sam"))
    }
}
