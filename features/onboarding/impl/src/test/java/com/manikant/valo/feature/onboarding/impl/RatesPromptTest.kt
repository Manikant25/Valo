package com.manikant.valo.feature.onboarding.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFound
import com.manikant.valo.feature.onboarding.impl.steps.RatesPrompt
import com.manikant.valo.feature.onboarding.impl.steps.ratesPrompt
import com.manikant.valo.feature.onboarding.impl.steps.toFound
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

/** O-08's daily exchange-rates question (APP_SPEC O-08). */
class RatesPromptTest {

    @Test
    fun `the currencies found besides the home one are listed once each, sorted`() {
        val ledger = LedgerView.empty(Currency.INR, TimeZone.UTC).copy(
            transactions = listOf(
                spend("a", Money(1_250, Currency.USD)),
                spend("b", Money(900, Currency.EUR)),
                spend("c", Money(40_000, Currency.INR)),
                spend("d", Money(300, Currency.USD)),
            ),
        )
        assertEquals(listOf("EUR", "USD"), PipelineState(ledger = ledger).toFound().otherCurrencies)
        assertEquals(
            emptyList<String>(),
            PipelineState(ledger = LedgerView.empty(Currency.INR, TimeZone.UTC)).toFound().otherCurrencies,
        )
    }

    @Test
    fun `asked once another currency turns up, until turned on or put off`() {
        val foreign = MoneyFound(otherCurrencies = listOf("USD"))
        assertEquals(RatesPrompt.Hidden, ratesPrompt(MoneyFound(), ratesOn = false, declined = false))
        assertEquals(RatesPrompt.Ask, ratesPrompt(foreign, ratesOn = false, declined = false))
        assertEquals(RatesPrompt.On, ratesPrompt(foreign, ratesOn = true, declined = false))
        assertEquals(RatesPrompt.Hidden, ratesPrompt(foreign, ratesOn = false, declined = true))
    }

    private fun spend(id: String, amount: Money) = Transaction(
        id = id,
        instrumentId = "i-4417",
        kind = TxnKind.PURCHASE,
        amount = amount,
        direction = Direction.DEBIT,
        occurredAt = Instant.parse("2026-03-06T05:30:00Z"),
        merchantId = null,
        counterparty = null,
        categoryId = null,
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )
}
