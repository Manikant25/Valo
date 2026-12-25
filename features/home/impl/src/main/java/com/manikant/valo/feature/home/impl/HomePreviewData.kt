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
    private val dirhamWallet = InstrumentRef("i-aed", InstrumentType.WALLET, "Zenora", null, "Zenora Travel Wallet")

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

    private val noEuros = Money.zero(Currency.EUR)
    private fun dirhams(amount: Long) = Money.ofMajor(amount, Currency.of("AED"))

    /**
     * A euro home currency over a rupee money map with daily rates off (#243 QA-06): nothing
     * converts, so every figure is in rupees and no total is a euro zero.
     */
    val noRateSnapshot = HomeSnapshot(
        period = snapshot.period,
        isCurrentMonth = true,
        spent = SpentSummary(
            total = noEuros,
            byChannel = emptyList(),
            byCategory = emptyList(),
            transactionCount = 0,
            notCounted = listOf(rupees(23_480)),
            notCountedCount = 62,
        ),
        owed = OwedSummary(
            total = noEuros,
            accounts = listOf(
                OwedAccount(card, noEuros, bill = null, anchored = true, notCounted = listOf(rupees(12_150))),
            ),
            notCounted = listOf(rupees(12_150)),
        ),
        reallyYours = ReallyYours(
            total = noEuros,
            holdings = listOf(
                Holding(savings, rupees(84_300), exact = true, counted = false),
                Holding(salary, rupees(36_910), exact = true, counted = false),
            ),
            notCounted = listOf(rupees(1_21_210)),
        ),
        coverage = CoverageSummary(
            percent = 0,
            spent = noEuros,
            unexplained = noEuros,
            exact = true,
            unexplainedItems = emptyList(),
            notConverted = listOf(rupees(23_480)),
        ),
    )

    /** A rupee home with dirham spends and a dirham wallet the daily rates don't cover (#243 QA-29). */
    val partlyConvertedSnapshot = snapshot.copy(
        spent = snapshot.spent.copy(notCounted = listOf(dirhams(180)), notCountedCount = 2),
        reallyYours = snapshot.reallyYours.copy(
            holdings = snapshot.reallyYours.holdings +
                Holding(dirhamWallet, dirhams(250), exact = true, counted = false),
            notCounted = listOf(dirhams(250)),
        ),
        coverage = snapshot.coverage.copy(percent = 86, notConverted = listOf(dirhams(180))),
    )

    val safeToSpendIncomplete: SafeToSpend =
        SafeToSpend.Incomplete(balances = listOf(rupees(1_21_210)), dues = emptyList())

    val safeToSpendPartlyConverted: SafeToSpend =
        SafeToSpend.Available(rupees(1_480), LocalDate(2026, 12, 31), notCounted = listOf(dirhams(250)))

    val safeToSpendUnavailable: SafeToSpend = SafeToSpend.NotAvailableYet

    val safeToSpendAvailable: SafeToSpend = SafeToSpend.Available(rupees(1_480), LocalDate(2026, 12, 31))
}
