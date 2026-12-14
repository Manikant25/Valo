package com.manikant.valo.feature.home.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.home.Bill
import com.manikant.valo.core.data.home.BillStatus
import com.manikant.valo.core.data.home.CategorySpend
import com.manikant.valo.core.data.home.ChannelSpend
import com.manikant.valo.core.data.home.CoverageSummary
import com.manikant.valo.core.data.home.Holding
import com.manikant.valo.core.data.home.HomeSnapshot
import com.manikant.valo.core.data.home.InstrumentRef
import com.manikant.valo.core.data.home.OwedAccount
import com.manikant.valo.core.data.home.OwedSummary
import com.manikant.valo.core.data.home.ReallyYours
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.data.home.SpentSummary
import com.manikant.valo.core.data.home.UnexplainedItem
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.domain.engines.CoverageEngine
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.SpendChannel
import kotlinx.datetime.LocalDate

/** A made-up month for previews and UI tests; never shown in the app. */
@Suppress("MagicNumber")
internal object HomePreviewData {

    private fun rupees(amount: Long) = Money.ofMajor(amount, Currency.INR)

    private val savings = InstrumentRef("i-8367", InstrumentType.BANK_ACCOUNT, "Kestrel", "8367", "Kestrel A/c ••8367")
    private val salary = InstrumentRef("i-8744", InstrumentType.BANK_ACCOUNT, "Zenora", "8744", "Zenora A/c ••8744")
    private val lite = InstrumentRef("i-lite", InstrumentType.UPI_LITE, "PayKite", null, "UPI Lite (PayKite)")
    private val cash = InstrumentRef(CoverageEngine.CASH, InstrumentType.CASH, null, null, null)
    private val card =
        InstrumentRef("i-8148", InstrumentType.CREDIT_CARD, "Kestrel", "8148", "Kestrel Credit Card ••8148")
    private val payLater = InstrumentRef("i-bnpl", InstrumentType.BNPL, "Lumen", null, "Lumen Pay Later")

    val snapshot = HomeSnapshot(
        period = DateRange(LocalDate(2026, 12, 1), LocalDate(2026, 12, 11)),
        isCurrentMonth = true,
        spent = SpentSummary(
            total = rupees(23_480),
            byChannel = listOf(
                ChannelSpend(SpendChannel.ACCOUNT, rupees(11_920)),
                ChannelSpend(SpendChannel.CREDIT_CARD, rupees(8_450)),
                ChannelSpend(SpendChannel.UPI_LITE_WALLET, rupees(1_610)),
                ChannelSpend(SpendChannel.BNPL, rupees(1_100)),
                ChannelSpend(SpendChannel.CASH, rupees(400)),
            ),
            byCategory = listOf(
                CategorySpend("rent", rupees(9_000)),
                CategorySpend("groceries", rupees(4_210)),
                CategorySpend("dining_out", rupees(3_360)),
                CategorySpend("shopping", rupees(2_890)),
                CategorySpend("transport", rupees(1_540)),
                CategorySpend("subscriptions", rupees(1_299)),
                CategorySpend("health", rupees(781)),
                CategorySpend("fuel", rupees(400)),
            ),
            transactionCount = 62,
        ),
        owed = OwedSummary(
            total = rupees(14_250),
            accounts = listOf(
                OwedAccount(
                    card,
                    rupees(12_150),
                    Bill(LocalDate(2026, 12, 23), rupees(9_800), rupees(9_800), BillStatus.DUE),
                    anchored = true,
                ),
                OwedAccount(
                    payLater,
                    rupees(2_100),
                    Bill(LocalDate(2026, 12, 5), rupees(1_400), Money.zero(Currency.INR), BillStatus.PAID),
                    anchored = true,
                ),
            ),
        ),
        reallyYours = ReallyYours(
            total = rupees(1_21_840),
            holdings = listOf(
                Holding(savings, rupees(84_300), exact = true),
                Holding(salary, rupees(36_910), exact = true),
                Holding(lite, rupees(630), exact = false),
                Holding(cash, null, exact = false),
            ),
        ),
        coverage = CoverageSummary(
            percent = 92,
            spent = rupees(23_480),
            unexplained = rupees(2_040),
            exact = false,
            unexplainedItems = listOf(
                UnexplainedItem(cash, rupees(3_000), rupees(1_400), rupees(1_600), exact = false),
                UnexplainedItem(lite, rupees(2_000), rupees(1_560), rupees(440), exact = false),
            ),
        ),
    )

    val pastMonthSnapshot = snapshot.copy(
        period = DateRange.month(2026, kotlinx.datetime.Month.NOVEMBER),
        isCurrentMonth = false,
        coverage = snapshot.coverage.copy(
            percent = 100,
            unexplained = Money.zero(Currency.INR),
            unexplainedItems = emptyList(),
        ),
        owed = OwedSummary(Money.zero(Currency.INR), emptyList()),
    )

    val safeToSpendUnavailable: SafeToSpend = SafeToSpend.NotAvailableYet

    val safeToSpendAvailable: SafeToSpend = SafeToSpend.Available(rupees(1_480), LocalDate(2026, 12, 31))
}
