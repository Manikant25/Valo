package com.manikant.valo.feature.accounts.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.SourceType
import kotlinx.datetime.LocalDate

/** Made-up instruments for previews and screen tests: fictional banks, two currencies. */
@Suppress("MagicNumber")
internal object AccountsPreviewData {

    private val euro = Currency("EUR", "€", 2, Currency.UnitName("euro", "euros"), Currency.UnitName("cent", "cents"))

    val account = instrument("i-2235", InstrumentType.BANK_ACCOUNT, "Northwind Bank ••2235", "2235", confirmed = true)
    val card = instrument("i-1049", InstrumentType.CREDIT_CARD, "Northwind Card ••1049", "1049")
    val debit = instrument("i-7781", InstrumentType.DEBIT_CARD, "Debit Card ••7781", "7781").copy(fundedBy = account.id)
    val travel = instrument("i-5521", InstrumentType.BANK_ACCOUNT, "Harbor A/c ••5521", "5521", confirmed = true)
    val parent = instrument("i-9001", InstrumentType.CREDIT_CARD, "Kestrel Card ••9001", "9001")

    val ready = AccountsUiState.Ready(
        groups = listOf(
            AccountGroup.TO_CONFIRM to listOf(
                item(card, 42, null, Currency.INR),
                item(debit, 12, null, Currency.INR, fundedBy = account.label),
            ),
            AccountGroup.BANK_ACCOUNTS to listOf(
                item(account, 230, Money(4_680_000, Currency.INR), Currency.INR),
                item(travel, 18, Money(98_050, euro), euro),
            ),
        ),
        notMine = listOf(parent),
        restored = false,
        busy = false,
    )

    private fun item(
        instrument: Instrument,
        transactions: Int,
        balance: Money?,
        currency: Currency,
        fundedBy: String? = null,
    ) = InstrumentItem(
        instrument = instrument,
        fundedByLabel = fundedBy,
        currencies = listOf(currency.code),
        transactions = transactions,
        firstSeen = LocalDate(2026, 1, 3),
        lastSeen = LocalDate(2026, 12, 14),
        sources = setOf(SourceType.SMS, SourceType.STATEMENT),
        balance = balance,
        mergedIn = emptyList(),
    )

    private fun instrument(
        id: String,
        type: InstrumentType,
        label: String,
        last4: String?,
        confirmed: Boolean = false,
    ) = Instrument(
        id = id,
        type = type,
        issuer = null,
        last4 = last4,
        label = label,
        fundedBy = null,
        statementDay = null,
        dueDay = null,
        confirmedByUser = confirmed,
    )
}
