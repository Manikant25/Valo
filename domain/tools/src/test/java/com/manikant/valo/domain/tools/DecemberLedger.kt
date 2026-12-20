package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.core.model.fx.FxRateTable
import com.manikant.valo.domain.engines.LedgerSnapshot
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/**
 * A small rupee ledger on Saturday 19 December 2026: salary on the 1st of three months, groceries,
 * food, an EMI, a card bill payment, a failed payment, a late fee, a euro hotel (rate ₹90) and a
 * dollar purchase with no rate. Shared by the tool tests.
 */
internal object DecemberLedger {

    val zone = TimeZone.of("Asia/Kolkata")
    val inr = Currency.INR
    val today = LocalDate(2026, 12, 19)

    val account = instrument("acct", InstrumentType.BANK_ACCOUNT, "Savings ••1234")
    val card = instrument("card", InstrumentType.CREDIT_CARD, "Card ••9876", statementDay = 18)

    val transactions = listOf(
        salary("2026-10-01"),
        salary("2026-11-01"),
        salary("2026-12-01").copy(balanceAfter = rupees(1_20_000)),
        txn("groceries-nov", "2026-11-05", account, TxnKind.PURCHASE, rupees(2_000), "groceries", "freshmart"),
        txn("failed", "2026-12-03", account, TxnKind.FAILED, rupees(1_200), counterparty = "GADGETSTORE"),
        txn("groceries", "2026-12-05", account, TxnKind.PURCHASE, rupees(2_500), "groceries", "freshmart"),
        txn("bill", "2026-12-08", account, TxnKind.CARD_BILL_PAYMENT, rupees(15_000)),
        txn("bill-card", "2026-12-08", card, TxnKind.CARD_BILL_PAYMENT, rupees(15_000), direction = Direction.CREDIT),
        txn("emi", "2026-12-10", account, TxnKind.EMI, rupees(8_500), "emi_loans", "phonefin"),
        txn("food", "2026-12-10", card, TxnKind.PURCHASE, rupees(800), "food_delivery", "quickbite"),
        // €100 × 90 = ₹9,000.
        txn("hotel", "2026-12-12", card, TxnKind.PURCHASE, Money(100_00, Currency.EUR), "travel", "seaview"),
        // No dollar rate: left out of every total.
        txn("app", "2026-12-13", card, TxnKind.PURCHASE, Money(10_00, Currency.USD), "shopping", "appstore"),
        txn("late-fee", "2026-12-14", card, TxnKind.FEE, rupees(500), "fees_interest"),
    )

    val snapshot = LedgerSnapshot(
        instruments = listOf(account, card),
        transactions = transactions,
        links = listOf(TxnLink("bill", "bill-card", LinkType.TRANSFER_PAIR)),
        cycles = listOf(
            CardCycle(
                "card",
                LocalDate(2026, 11, 18),
                LocalDate(2026, 12, 8),
                rupees(15_000),
                rupees(750),
                rupees(15_000),
            ),
        ),
        homeCurrency = inr,
        zone = zone,
        // Rates older than a week aren't used, so there's one for the hotel's day and one for today.
        rates = FxRateTable(listOf(12, 19).map { FxRate.parse(Currency.EUR, inr, LocalDate(2026, 12, it), "90") }),
    )

    fun rupees(amount: Long) = Money.ofMajor(amount, inr)

    fun salary(on: String) =
        txn("salary-$on", on, account, TxnKind.INCOME, rupees(1_00_000), counterparty = "ACME PAYROLL")

    fun instrument(id: String, type: InstrumentType, label: String, statementDay: Int? = null) = Instrument(
        id = id,
        type = type,
        issuer = null,
        last4 = null,
        label = label,
        fundedBy = null,
        statementDay = statementDay,
        dueDay = null,
        confirmedByUser = true,
    )

    @Suppress("LongParameterList")
    fun txn(
        id: String,
        on: String,
        instrument: Instrument,
        kind: TxnKind,
        amount: Money,
        category: String? = null,
        merchant: String? = null,
        counterparty: String? = null,
        direction: Direction = if (kind == TxnKind.INCOME) Direction.CREDIT else Direction.DEBIT,
    ) = Transaction(
        id = id,
        instrumentId = instrument.id,
        kind = kind,
        amount = amount,
        direction = direction,
        occurredAt = LocalDateTime.parse("${on}T12:00:00").toInstant(zone),
        merchantId = merchant,
        counterparty = counterparty,
        categoryId = category,
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )
}
