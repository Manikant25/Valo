package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.ui.money.MoneyChannel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** Made-up rows (fictional merchants and banks) for previews and screenshot tests. */
internal object ActivityPreviewData {

    val today = LocalDate(2026, 12, 24)

    private class Spec(
        val id: String,
        val title: String?,
        val kind: TxnKind,
        val category: String?,
        val channel: MoneyChannel,
        val major: Long,
        val amountKind: AmountKind,
        val date: LocalDate,
        val time: LocalTime,
        val currency: Currency = Currency.INR,
        val homeMajor: Long? = null,
        val noRate: Boolean = false,
    )

    private fun Spec.row() = ActivityRow(
        id = id,
        title = title,
        kind = kind,
        categoryId = category,
        channel = channel,
        channelLabel = "Kestrel",
        last4 = if (channel == MoneyChannel.Card) "4821" else null,
        date = date,
        time = time,
        amount = Money.ofMajor(major, currency),
        amountKind = amountKind,
        homeAmount = homeMajor?.let { Money.ofMajor(it, Currency.INR) },
        noRate = noRate,
        instrumentId = if (channel == MoneyChannel.Card) "card" else "account",
        instrumentLabel = if (channel == MoneyChannel.Card) "Kestrel Card ••4821" else "Kestrel Savings",
        taggable = kind == TxnKind.PURCHASE,
    )

    private val yesterday = LocalDate(2026, 12, 23)

    val rows: List<ActivityRow> = listOf(
        Spec(
            "t1", "Green Basket", TxnKind.PURCHASE, "groceries", MoneyChannel.Upi, 640,
            AmountKind.Debit, today, LocalTime(18, 40),
        ),
        Spec(
            "t7", "Ravi Mehra", TxnKind.PURCHASE, "vegetable_seller", MoneyChannel.Upi, 80,
            AmountKind.Debit, today, LocalTime(12, 20),
        ),
        Spec(
            "t8", "Mohan Lal", TxnKind.PURCHASE, null, MoneyChannel.Upi, 40,
            AmountKind.Debit, today, LocalTime(8, 10),
        ),
        Spec(
            "t2", "Cloudline Music", TxnKind.PURCHASE, "subscriptions", MoneyChannel.Card, 12,
            AmountKind.Debit, today, LocalTime(9, 5), currency = Currency.EUR, homeMajor = 1_080,
        ),
        Spec(
            "t3", null, TxnKind.CARD_BILL_PAYMENT, null, MoneyChannel.Upi, 18_500,
            AmountKind.Transfer, yesterday, LocalTime(20, 15),
        ),
        Spec(
            "t4", "Orbit Salary", TxnKind.INCOME, "other", MoneyChannel.Upi, 52_000,
            AmountKind.Credit, yesterday, LocalTime(10, 0),
        ),
        Spec(
            "t5", "Harbor Books", TxnKind.PURCHASE, "shopping", MoneyChannel.Card, 25,
            AmountKind.Debit, LocalDate(2026, 12, 20), LocalTime(16, 30), currency = Currency.USD, noRate = true,
        ),
        Spec(
            "t6", "Fresh Fields", TxnKind.PURCHASE, "groceries", MoneyChannel.Card, 1_250,
            AmountKind.Debit, LocalDate(2026, 12, 20), LocalTime(11, 10),
        ),
    ).map { it.row() }

    val state = ActivityUiState(restored = true, days = rows.byDay(), total = rows.size, facets = facetsOf(rows))

    /** Groceries this month: the chips show what is chosen and the summary what it adds up to. */
    val filtered: ActivityUiState = run {
        val filter = ActivityFilter(period = ActivityPeriod.THIS_MONTH, categoryIds = setOf("groceries"))
        val kept = rows.filtered(filter, today)
        ActivityUiState(
            days = kept.byDay(),
            restored = true,
            total = rows.size,
            filter = filter,
            facets = facetsOf(rows),
            summary = summaryOf(kept, Currency.INR),
        )
    }

    private val monthStart = LocalDate(2026, 12, 1)
    private val monthEnd = LocalDate(2026, 12, 31)
    private val refund = Money.ofMajor(40, Currency.INR)

    /** A-02 for [id]: a purchase seen in an SMS and a statement, with a refund linked, made up. */
    fun detail(id: String): TransactionDetail? = rows.firstOrNull { it.id == id }?.let { row ->
        TransactionDetail(
            row = row.copy(note = "Weekly groceries"),
            refNo = "412233445566",
            seenIn = listOf(
                SeenIn(SourceType.SMS, sender = "VM-KESTRL"),
                SeenIn(
                    SourceType.STATEMENT,
                    statementFrom = monthStart,
                    statementTo = monthEnd,
                ),
            ),
            links = listOf(
                LinkedItem(
                    LinkType.REFUND_OF,
                    outgoing = false,
                    otherId = "t6",
                    title = "Green Basket",
                    amount = refund,
                    date = today,
                ),
            ),
            fx = null,
        )
    }
}
