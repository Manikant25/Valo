package com.manikant.valo.core.model

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import org.junit.Test
import kotlin.time.Instant

class ModelInvariantsTest {

    private fun transaction(amount: Long, confidence: Float = 1f) = Transaction(
        id = "t1",
        instrumentId = "i1",
        kind = TxnKind.PURCHASE,
        amount = Money(amount, Currency.INR),
        direction = Direction.DEBIT,
        occurredAt = Instant.fromEpochSeconds(1_767_225_600),
        merchantId = null,
        counterparty = null,
        categoryId = null,
        refNo = null,
        balanceAfter = null,
        confidence = confidence,
        note = null,
    )

    @Test
    fun `a valid transaction builds`() {
        transaction(amount = 450_00)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `amount is a magnitude, never negative`() {
        transaction(amount = -1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `confidence outside 0 to 1 is rejected`() {
        transaction(amount = 1, confidence = 1.5f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `full card numbers are never stored`() {
        Instrument(
            id = "i1",
            type = InstrumentType.CREDIT_CARD,
            issuer = "Kestrel Bank",
            last4 = "4111111111111111",
            label = "Card",
            fundedBy = null,
            statementDay = 5,
            dueDay = 25,
            confirmedByUser = false,
        )
    }
}
