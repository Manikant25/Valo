package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.ui.money.MoneyChannel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** QA-18 (#259): A-01's search and filters. Fictional merchants, made-up amounts. */
class ActivityFilterTest {

    private val today = LocalDate(2026, 12, 24)

    @Suppress("LongParameterList")
    private fun row(
        id: String,
        title: String? = null,
        date: LocalDate = today,
        minor: Long = 10_000,
        currency: Currency = Currency.INR,
        kind: AmountKind = AmountKind.Debit,
        category: String? = "groceries",
        instrument: String = "acct",
        note: String? = null,
        counterparty: String? = null,
        home: Money? = null,
    ) = ActivityRow(
        id = id,
        title = title,
        kind = if (kind == AmountKind.Transfer) TxnKind.INTERNAL_TRANSFER else TxnKind.PURCHASE,
        categoryId = category,
        channel = MoneyChannel.Upi,
        channelLabel = "Kestrel",
        last4 = null,
        date = date,
        time = LocalTime(10, 0),
        amount = Money(minor, currency),
        amountKind = kind,
        homeAmount = home,
        noRate = false,
        instrumentId = instrument,
        instrumentLabel = "Kestrel Savings",
        note = note,
        counterparty = counterparty,
    )

    private fun List<ActivityRow>.ids(filter: ActivityFilter) = filtered(filter, today).map { it.id }

    @Test
    fun `the default filter keeps everything, as the same list`() {
        val rows = listOf(row("a"), row("b"))
        assertSame(rows, rows.filtered(ActivityFilter(), today))
    }

    @Test
    fun `search finds the name, the note, the payee id and the category, ignoring case and word order`() {
        val rows = listOf(
            row("a", title = "Green Basket"),
            row("b", title = "Iron Temple", note = "monthly gym fee"),
            row("c", counterparty = "sam.veggies@kestrel"),
            row("d", title = "Quick Bite", category = "food_delivery"),
        )
        assertEquals(listOf("a"), rows.ids(ActivityFilter(query = "basket GREEN")))
        assertEquals(listOf("b"), rows.ids(ActivityFilter(query = "gym")))
        assertEquals(listOf("c"), rows.ids(ActivityFilter(query = "veggies")))
        assertEquals(listOf("d"), rows.ids(ActivityFilter(query = "food deliv")))
        assertEquals(emptyList<String>(), rows.ids(ActivityFilter(query = "basket gym")))
    }

    @Test
    fun `a number finds amounts equal to it, with or without symbol, commas and paise`() {
        val rows = listOf(
            row("a", minor = 45_000),
            row("b", minor = 129_950),
            row("c", minor = 4_500),
            row("d", minor = 1_200, currency = Currency.EUR, home = Money(108_000, Currency.INR)),
        )
        assertEquals(listOf("a"), rows.ids(ActivityFilter(query = "450")))
        assertEquals(listOf("a"), rows.ids(ActivityFilter(query = "₹450")))
        assertEquals(listOf("b"), rows.ids(ActivityFilter(query = "1,299.50")))
        assertEquals(listOf("d"), rows.ids(ActivityFilter(query = "1080")))
        assertEquals(listOf("d"), rows.ids(ActivityFilter(query = "12")))
    }

    @Test
    fun `periods count back from today, and last month is the whole calendar month`() {
        val rows = listOf(
            row("today"),
            row("dec1", date = LocalDate(2026, 12, 1)),
            row("nov30", date = LocalDate(2026, 11, 30)),
            row("nov1", date = LocalDate(2026, 11, 1)),
            row("sep26", date = LocalDate(2026, 9, 26)),
            row("jan", date = LocalDate(2026, 1, 2)),
            row("lastYear", date = LocalDate(2025, 12, 31)),
        )
        assertEquals(listOf("today", "dec1"), rows.ids(ActivityFilter(period = ActivityPeriod.THIS_MONTH)))
        assertEquals(listOf("nov30", "nov1"), rows.ids(ActivityFilter(period = ActivityPeriod.LAST_MONTH)))
        assertEquals(
            listOf("today", "dec1", "nov30", "nov1", "sep26"),
            rows.ids(ActivityFilter(period = ActivityPeriod.LAST_90_DAYS)),
        )
        assertEquals(7 - 1, rows.ids(ActivityFilter(period = ActivityPeriod.THIS_YEAR)).size)
    }

    @Test
    fun `category, account, type, currency and amount filters combine`() {
        val rows = listOf(
            row("groc", category = "groceries", minor = 50_000),
            row("none", category = null, minor = 50_000),
            row("card", instrument = "card", minor = 50_000),
            row("xfer", kind = AmountKind.Transfer, minor = 50_000),
            row("in", kind = AmountKind.Credit, minor = 50_000),
            row("eur", currency = Currency.EUR, minor = 50_000),
            row("small", minor = 5_000),
        )
        assertEquals(listOf("none"), rows.ids(ActivityFilter(categoryIds = setOf(ActivityFilter.UNCATEGORISED))))
        assertEquals(listOf("card"), rows.ids(ActivityFilter(instrumentIds = setOf("card"))))
        assertEquals(listOf("xfer"), rows.ids(ActivityFilter(flows = setOf(ActivityFlow.NOT_COUNTED))))
        assertEquals(listOf("in"), rows.ids(ActivityFilter(flows = setOf(ActivityFlow.RECEIVED))))
        assertEquals(listOf("eur"), rows.ids(ActivityFilter(currencies = setOf("EUR"))))
        assertEquals(listOf("small"), rows.ids(ActivityFilter(maxAmount = 100)))
        assertEquals(
            listOf("groc", "card"),
            rows.ids(
                ActivityFilter(
                    categoryIds = setOf("groceries"),
                    flows = setOf(ActivityFlow.SPENT),
                    currencies = setOf("INR"),
                    minAmount = 400,
                    maxAmount = 600,
                ),
            ),
        )
    }

    @Test
    fun `facets offer only what the ledger has, most used first`() {
        val facets = facetsOf(
            listOf(
                row("a", category = "groceries"),
                row("b", category = "groceries"),
                row("c", category = null, instrument = "card"),
                row("d", currency = Currency.EUR),
            ),
        )
        assertEquals(listOf("groceries", ActivityFilter.UNCATEGORISED), facets.categories.map { it.id })
        assertEquals(listOf(3, 1), facets.categories.map { it.count })
        assertEquals(listOf("acct", "card"), facets.instruments.map { it.id })
        assertEquals(listOf("INR", "EUR"), facets.currencies.map { it.id })
    }

    @Test
    fun `the summary adds counted spending and money in, in the home currency`() {
        val summary = summaryOf(
            listOf(
                row("a", minor = 10_000),
                row("b", minor = 1_200, currency = Currency.EUR, home = Money(108_000, Currency.INR)),
                row("c", minor = 900, currency = Currency.USD),
                row("x", minor = 500_000, kind = AmountKind.Transfer),
                row("i", minor = 200_000, kind = AmountKind.Credit),
            ),
            Currency.INR,
        )
        assertEquals(5, summary.count)
        assertEquals(Money(118_000, Currency.INR), summary.spent)
        assertEquals(Money(200_000, Currency.INR), summary.received)
    }
}
