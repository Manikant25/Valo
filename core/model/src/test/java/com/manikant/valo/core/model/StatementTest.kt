package com.manikant.valo.core.model

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatementTest {

    private fun inr(paise: Long) = Money(paise, Currency.INR)

    private fun line(id: String, paise: Long, direction: Direction) = StatementLine(
        id = id,
        date = LocalDate(2026, 1, 5),
        description = "line $id",
        amount = inr(paise),
        direction = direction,
        refNo = null,
        balanceAfter = null,
    )

    private fun statement(closing: Long) = Statement(
        id = "s1",
        instrumentLast4 = "8535",
        periodStart = LocalDate(2026, 1, 1),
        periodEnd = LocalDate(2026, 1, 31),
        openingBalance = inr(10_000_00),
        closingBalance = inr(closing),
        lines = listOf(line("a", 2_500_00, Direction.CREDIT), line("b", 1_200_50, Direction.DEBIT)),
    )

    @Test
    fun `opening plus credits minus debits equals closing`() {
        assertTrue(statement(closing = 11_299_50).balances)
    }

    @Test
    fun `a statement off by one paisa does not balance`() {
        assertFalse(statement(closing = 11_299_49).balances)
    }
}
