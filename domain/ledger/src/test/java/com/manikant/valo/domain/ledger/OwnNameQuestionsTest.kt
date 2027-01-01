package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

/**
 * #294, after the phone check: while Valo knows no name of the user, a large payment to a person's
 * name is asked about ("Is <name> you?"), once; a shop never is. Synthetic names and amounts.
 */
class OwnNameQuestionsTest {

    private var next = 0

    private fun paid(payee: String, rupees: Long, day: Int = 5, kind: TxnKind = TxnKind.PURCHASE) = Transaction(
        id = "t${next++}",
        instrumentId = "i-8744",
        kind = kind,
        amount = Money.ofMajor(rupees, Currency.INR),
        direction = Direction.DEBIT,
        occurredAt = Instant.parse("2026-12-${day.toString().padStart(2, '0')}T06:00:00Z"),
        merchantId = null,
        counterparty = payee,
        categoryId = null,
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )

    private val december = listOf(
        paid("ARJUN MEHTA", 80_000),
        paid("LUMEN HOUSING FINANCE", 23_000),
        paid("MR B RAVI KUMAR", 2_600),
        paid("CORNER CAFE", 450),
    ) + (10..20).map { paid("GREEN BASKET", 3_500, day = it) }

    @Test
    fun `with no name known, the month's large payment to a person is asked about, not a shop or a small one`() {
        val questions = OwnNameQuestions.find(december, OwnParties())

        assertEquals(listOf("ARJUN MEHTA"), questions.map { it.name })
        assertEquals(Money.ofMajor(80_000, Currency.INR), questions.single().sent)
    }

    @Test
    fun `a no moves on only to another large one, and a yes stops these questions`() {
        val refused = OwnParties().apply { refuse("Arjun Mehta") }
        assertEquals(emptyList<OwnNameQuestion>(), OwnNameQuestions.find(december, refused))

        val twoLarge = december + paid("PRIYA NAIR", 30_000)
        assertEquals(listOf("PRIYA NAIR"), OwnNameQuestions.find(twoLarge, refused).map { it.name })

        val confirmed = OwnParties().apply { confirm("Arjun Mehta") }
        assertEquals(emptyList<OwnNameQuestion>(), OwnNameQuestions.find(twoLarge, confirmed))
    }

    @Test
    fun `a one-word profile name may be a nickname, so a large payment is still asked about, and its first name too`() {
        val nickname = OwnParties(listOf("Priya"))

        val asked = OwnNameQuestions.find(december + paid("PRIYA NAIR", 500), nickname).map { it.name }

        assertEquals(listOf("ARJUN MEHTA", "PRIYA NAIR"), asked)
    }

    @Test
    fun `once a full name is known, size alone asks nothing`() {
        assertEquals(emptyList<OwnNameQuestion>(), OwnNameQuestions.find(december, OwnParties(listOf("Priya Nair"))))
    }
}
