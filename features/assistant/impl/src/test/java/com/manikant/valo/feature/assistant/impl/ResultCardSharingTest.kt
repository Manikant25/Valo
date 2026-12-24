package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.feature.assistant.impl.ResultCard.RowLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-05: what a shared picture of a result card leaves out. */
class ResultCardSharingTest {

    private fun card(run: ToolOutcome.Done): ResultCard = checkNotNull(ResultCard.of(listOf(run)))

    private fun ResultCard.hidden(): ResultCard = withoutNames { kind, n -> "$kind $n" }

    @Test
    fun `merchants become numbered stand-ins, the others line stays`() {
        val spend = card(CardFixtures.byMerchant).hidden() as ResultCard.Spend
        assertEquals(
            listOf(RowLabel.Name("Name 1"), RowLabel.Name("Name 2"), RowLabel.Others(3)),
            spend.rows.map { it.label },
        )
        // Bar lengths and amounts are untouched: privacy mode masks the amounts while drawing.
        assertEquals(
            (card(CardFixtures.byMerchant) as ResultCard.Spend).rows.map {
                it.fraction
            },
            spend.rows.map { it.fraction },
        )
    }

    @Test
    fun `categories are not names and stay`() {
        val byCategory = card(CardFixtures.byCategory)
        assertFalse(byCategory.hasNames)
        assertEquals(byCategory, byCategory.hidden())
    }

    @Test
    fun `accounts, payees and payments are left out on every card that has them`() {
        val owed = card(CardFixtures.owed).hidden() as ResultCard.Owed
        assertEquals(listOf("Account 1", "Account 2"), owed.accounts.map { it.name })

        val dues = card(CardFixtures.dues).hidden() as ResultCard.Dues
        assertEquals(listOf("Payment 1", "Payment 2"), dues.items.map { it.label })

        val refunds = card(CardFixtures.refunds).hidden() as ResultCard.Refunds
        assertEquals("Payee 1", refunds.items.single().payee)
        assertNull(refunds.items.single().instrument)

        val unexplained = card(CardFixtures.unexplained).hidden() as ResultCard.Unexplained
        assertEquals("Account 1", unexplained.items.single().instrument)

        val balance = (card(CardFixtures.balance) as ResultCard.BalanceChange).copy(instrument = "Cobalt A/c ••1234")
        assertTrue(balance.hasNames)
        assertNull((balance.hidden() as ResultCard.BalanceChange).instrument)

        val transactions = card(CardFixtures.transactions).hidden() as ResultCard.Transactions
        assertEquals("Payee 1", transactions.rows.single().payee)
        assertNull(transactions.rows.single().instrument)
    }

    @Test
    fun `cards without names are shared as they are`() {
        listOf(CardFixtures.compare, CardFixtures.safe, CardFixtures.afford, CardFixtures.avoidable, CardFixtures.cut)
            .map(::card)
            .forEach { card ->
                assertFalse(card.hasNames)
                assertEquals(card, card.hidden())
            }
    }

    @Test
    fun `charts can be shared, lists of payments can't`() {
        assertFalse(card(CardFixtures.transactions).shareable)
        assertFalse(card(CardFixtures.recurring).shareable)
        CardFixtures.everyCard.map(::card)
            .filterNot { it is ResultCard.Transactions || it is ResultCard.Recurring }
            .forEach { assertTrue("$it", it.shareable) }
    }
}
