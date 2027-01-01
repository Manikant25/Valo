package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.INDIA
import com.manikant.valo.core.data.profile.OwnerNames
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.CapturedTransaction
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/**
 * #294: the profile's name reaches the ledger, so money sent to the user's own account at a bank
 * Valo doesn't read isn't spending. Synthetic names and amounts.
 */
class OwnerNamesLedgerTest {

    private fun debit(id: String, payee: String, minor: Long) = CapturedTransaction(
        RawMessage(
            id,
            SourceType.SMS,
            "VM-ZENBNK-T",
            "Rs debited from A/c XX8744",
            Instant.parse("2026-11-02T05:00:00Z"),
        ),
        ExtractedTransaction(
            rawMessageId = id,
            kind = TxnKind.PURCHASE,
            amount = Money(minor, Currency.INR),
            direction = Direction.DEBIT,
            accountLast4 = "8744",
            merchant = payee,
            refNo = null,
            balance = null,
            date = null,
            parsedBy = ParsedBy.TEMPLATE,
            confidence = 1f,
        ),
    )

    private fun build(owners: OwnerNames, vararg extra: CapturedTransaction): LedgerView {
        val inputs = LedgerInputs(
            captured = listOf(debit("own", "MEHTA ARJUN", 50_000_00), debit("shop", "CORNER CAFE", 450_00)) + extra,
            cardStatements = emptyList(),
            statements = emptyList(),
            rules = emptyList(),
            regions = INDIA,
            zone = TimeZone.of("Asia/Kolkata"),
            owners = owners,
        )
        return LedgerBuilder.build(inputs, Currency.INR).view
    }

    private fun kinds(owners: OwnerNames): Map<String, TxnKind> =
        build(owners).transactions.associate { it.counterparty.orEmpty() to it.kind }

    @Test
    fun `a transfer to the profile's name is not spending`() {
        val kinds = kinds(OwnerNames(profile = listOf("Arjun Mehta")))

        assertEquals(TxnKind.INTERNAL_TRANSFER, kinds["MEHTA ARJUN"])
        assertEquals(TxnKind.PURCHASE, kinds["CORNER CAFE"])
    }

    @Test
    fun `without a name it stays a purchase, as before`() {
        assertEquals(TxnKind.PURCHASE, kinds(OwnerNames.NONE)["MEHTA ARJUN"])
    }

    @Test
    fun `a payee the user confirmed is a transfer, and one they refused is spending whatever the profile says`() {
        assertEquals(TxnKind.INTERNAL_TRANSFER, kinds(OwnerNames(confirmed = setOf("Mehta Arjun")))["MEHTA ARJUN"])
        assertEquals(TxnKind.INTERNAL_TRANSFER, kinds(OwnerNames(confirmed = setOf("CORNER CAFE")))["CORNER CAFE"])

        val refused = OwnerNames(profile = listOf("Arjun Mehta"), refused = setOf("MEHTA ARJUN"))
        assertEquals(TxnKind.PURCHASE, kinds(refused)["MEHTA ARJUN"])
    }

    @Test
    fun `a full name sharing a first-name profile is asked about, until answered`() {
        val firstOnly = OwnerNames(profile = listOf("Arjun"))
        val twice = debit("own2", "ARJUN MEHTA", 20_000_00)

        val question = build(firstOnly, twice).ownNameQuestions.single()

        assertTrue(question.name in setOf("MEHTA ARJUN", "ARJUN MEHTA"))
        assertEquals(Money(70_000_00, Currency.INR), question.sent)
        assertEquals(2, question.payments)
        assertEquals(emptyList<Any>(), build(firstOnly.copy(refused = setOf("Arjun Mehta")), twice).ownNameQuestions)
        assertEquals(emptyList<Any>(), build(firstOnly.copy(confirmed = setOf("Arjun Mehta")), twice).ownNameQuestions)
    }
}
