package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.ui.money.MoneyChannel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** Made-up rows (fictional merchants and banks) for previews and screenshot tests. */
internal object ActivityPreviewData {

    val today = LocalDate(2026, 12, 24)

    private fun row(
        id: String,
        title: String?,
        kind: TxnKind,
        category: String?,
        channel: MoneyChannel,
        major: Long,
        amountKind: AmountKind,
        time: LocalTime,
        currency: Currency = Currency.INR,
        homeMajor: Long? = null,
        noRate: Boolean = false,
    ) = ActivityRow(
        id = id,
        title = title,
        kind = kind,
        categoryId = category,
        channel = channel,
        channelLabel = "Kestrel",
        last4 = if (channel == MoneyChannel.Card) "4821" else null,
        time = time,
        amount = Money.ofMajor(major, currency),
        amountKind = amountKind,
        homeAmount = homeMajor?.let { Money.ofMajor(it, Currency.INR) },
        noRate = noRate,
    )

    val state = ActivityUiState(
        restored = true,
        days = listOf(
            ActivityDay(
                today,
                listOf(
                    row(
                        "t1",
                        "Green Basket",
                        TxnKind.PURCHASE,
                        "groceries",
                        MoneyChannel.Upi,
                        640,
                        AmountKind.Debit,
                        LocalTime(18, 40),
                    ),
                    row(
                        "t2", "Cloudline Music", TxnKind.PURCHASE, "subscriptions", MoneyChannel.Card, 12,
                        AmountKind.Debit, LocalTime(9, 5), currency = Currency.EUR, homeMajor = 1_080,
                    ),
                ),
            ),
            ActivityDay(
                LocalDate(2026, 12, 23),
                listOf(
                    row(
                        "t3",
                        null,
                        TxnKind.CARD_BILL_PAYMENT,
                        null,
                        MoneyChannel.Upi,
                        18_500,
                        AmountKind.Transfer,
                        LocalTime(20, 15),
                    ),
                    row(
                        "t4",
                        "Orbit Salary",
                        TxnKind.INCOME,
                        "other",
                        MoneyChannel.Upi,
                        52_000,
                        AmountKind.Credit,
                        LocalTime(10, 0),
                    ),
                ),
            ),
            ActivityDay(
                LocalDate(2026, 12, 20),
                listOf(
                    row(
                        "t5", "Harbor Books", TxnKind.PURCHASE, "shopping", MoneyChannel.Card, 25,
                        AmountKind.Debit, LocalTime(16, 30), currency = Currency.USD, noRate = true,
                    ),
                ),
            ),
        ),
    )
}
