package com.manikant.valo.core.database.mapper

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.entity.TransactionEntity
import com.manikant.valo.core.database.fixtures.Fixtures
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.Merchant
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.TxnSource
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EntityMappersTest {

    @Test
    fun instrumentRoundTrips() {
        val card = Fixtures.creditCard
        assertEquals(card, card.toEntity().toModel())
        val cash = Fixtures.instrument(id = "cash", last4 = null).copy(issuer = null, statementDay = null)
        assertEquals(cash, cash.toEntity().toModel())
    }

    @Test
    fun transactionRoundTripsWithEveryOptionalField() {
        val full = Fixtures.transaction(id = "t1").copy(
            merchantId = "m1",
            counterparty = "kirana@upi",
            categoryId = "groceries",
            refNo = "412345678901",
            balanceAfter = Money(1_234_567L, Currency.INR),
            note = "milk",
        )
        assertEquals(full, full.toEntity().toModel())

        val bare = Fixtures.transaction(id = "t2")
        assertEquals(bare, bare.toEntity().toModel())
    }

    @Test
    fun transactionStoresMinorUnitsCurrencyAndEpochMillis() {
        val txn = Fixtures.transaction(id = "t1", amountMinor = 148_050L, at = Fixtures.day(5))
        val entity = txn.toEntity()
        assertEquals(148_050L, entity.amountMinor)
        assertEquals("INR", entity.currency)
        assertEquals(txn.occurredAt.toEpochMilliseconds(), entity.occurredAt)
        assertEquals("PURCHASE", entity.kind)
        assertEquals("DEBIT", entity.direction)
    }

    @Test
    fun largestAmountsSurviveExactly() {
        val txn = Fixtures.transaction(id = "t1", amountMinor = Long.MAX_VALUE)
        assertEquals(Long.MAX_VALUE, txn.toEntity().toModel().amount.minor)
    }

    @Test
    fun anyIsoCurrencyRoundTripsWithItsMinorUnits() {
        listOf("USD", "EUR", "JPY", "KWD", "CHF").forEach { code ->
            val row = Fixtures.transaction(id = "t1").toEntity().copy(currency = code, amountMinor = 12_345L)
            val amount = row.toModel().amount
            assertEquals(Currency.of(code), amount.currency)
            assertEquals(12_345L, amount.minor)
            assertEquals(row, row.toModel().toEntity())
        }
    }

    @Test
    fun unknownCurrencyFailsInsteadOfGuessing() {
        val row: TransactionEntity = Fixtures.transaction(id = "t1").toEntity().copy(currency = "XYZ")
        assertThrows(IllegalArgumentException::class.java) { row.toModel() }
    }

    @Test
    fun invalidStoredLast4IsRejectedOnRead() {
        val row = Fixtures.creditCard.toEntity().copy(last4 = "123456789012")
        assertThrows(IllegalArgumentException::class.java) { row.toModel() }
    }

    @Test
    fun sourcesAndLinksRoundTrip() {
        val source = TxnSource("t1", SourceType.NOTIFICATION, "raw-1", ParsedBy.LEARNED_TEMPLATE)
        assertEquals(source, source.toEntity().toModel())
        val link = TxnLink("refund", "purchase", LinkType.REFUND_OF)
        assertEquals(link, link.toEntity().toModel())
    }

    @Test
    fun cardCycleRoundTripsAndStoresEpochDays() {
        val cycle = CardCycle(
            instrumentId = "card",
            statementDate = LocalDate(2026, 3, 12),
            dueDate = LocalDate(2026, 4, 1),
            totalDue = Money(4_250_000L, Currency.INR),
            minDue = null,
            paid = Money.zero(Currency.INR),
        )
        val entity = cycle.toEntity()
        assertEquals(LocalDate(2026, 3, 12).toEpochDays(), entity.statementDate)
        assertEquals(cycle, entity.toModel())
    }

    @Test
    fun merchantAliasesAndTemplateFieldMapRoundTrip() {
        val merchant = Merchant("m1", "Amazon", listOf("AMZN PAY*IN", "Amazon \"Pay\"", "a,b\nc"), "shopping")
        assertEquals(merchant, merchant.toEntity().toModel())
        val noAliases = merchant.copy(aliases = emptyList(), categoryId = null)
        assertEquals(noAliases, noAliases.toEntity().toModel())

        val template = LearnedTemplate(
            id = "lt1",
            senderHeader = "CP-KSTRBK-T",
            pattern = """Rs\.?(?<amount>[\d,.]+) debited""",
            fieldMap = mapOf("amount" to "amount", "acct" to "account_last4"),
            verifiedCount = 3,
        )
        assertEquals(template, template.toEntity().toModel())
    }

    @Test
    fun rulesGoalsAndBudgetsRoundTrip() {
        val rule = Rule("r1", "SWIGGY", "food", TxnKind.PURCHASE)
        assertEquals(rule, rule.toEntity().toModel())
        val categoryOnly = rule.copy(kind = null)
        assertEquals(categoryOnly, categoryOnly.toEntity().toModel())

        val goal =
            Goal(
                "g1",
                "Trip",
                Money.ofMajor(50_000, Currency.INR),
                LocalDate(2027, 1, 31),
                GoalTracking.VIRTUAL_ENVELOPE,
            )
        assertEquals(goal, goal.toEntity().toModel())

        val budget = Budget("food", Money.ofMajor(8_000, Currency.INR))
        assertEquals(budget, budget.toEntity().toModel())
    }

    @Test
    fun embeddingRoundTripsBitForBit() {
        val vector = floatArrayOf(0f, -0f, 1.5f, -3.25e-7f, Float.MAX_VALUE, Float.MIN_VALUE, 0.1f)
        val blob = vector.toEmbeddingBlob()
        assertEquals(vector.size * 4, blob.size)
        assertArrayEquals(
            vector.map {
                it.toRawBits()
            }.toIntArray(),
            blob.toEmbedding().map { it.toRawBits() }.toIntArray(),
        )
    }

    @Test
    fun embeddingIsLittleEndianFloat32() {
        // 1.0f is 0x3F800000.
        assertArrayEquals(byteArrayOf(0, 0, 0x80.toByte(), 0x3F), floatArrayOf(1f).toEmbeddingBlob())
    }

    @Test
    fun truncatedEmbeddingIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { ByteArray(5).toEmbedding() }
    }
}
