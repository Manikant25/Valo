package com.manikant.valo.domain.engines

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
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

val IST = TimeZone.of("Asia/Kolkata")

fun inr(paise: Long) = Money(paise, Currency.INR)

fun instrument(
    id: String,
    type: InstrumentType,
    fundedBy: String? = null,
    issuer: String? = null,
    statementDay: Int? = null,
) = Instrument(
    id = id,
    type = type,
    issuer = issuer,
    last4 = null,
    label = id,
    fundedBy = fundedBy,
    statementDay = statementDay,
    dueDay = null,
    confirmedByUser = true,
)

/** A small money map: a salary account, its debit card, a credit card, a BNPL account, UPI Lite, a wallet and cash. */
val ACCOUNT = instrument("acct", InstrumentType.BANK_ACCOUNT)
val DEBIT_CARD = instrument("dc", InstrumentType.DEBIT_CARD, fundedBy = "acct")
val CARD = instrument("card", InstrumentType.CREDIT_CARD, statementDay = 18)
val BNPL = instrument("bnpl", InstrumentType.BNPL)
val LITE = instrument("lite", InstrumentType.UPI_LITE, fundedBy = "acct", issuer = "paykite")
val WALLET = instrument("wallet", InstrumentType.WALLET, fundedBy = "acct", issuer = "pcktly")
val CASH = instrument("cash", InstrumentType.CASH)
val ALL_INSTRUMENTS = listOf(ACCOUNT, DEBIT_CARD, CARD, BNPL, LITE, WALLET, CASH)

/** `"2026-01-05"` at noon India time, or `"2026-01-05 23:59"`. */
fun txn(
    id: String,
    on: String,
    instrument: Instrument,
    kind: TxnKind,
    paise: Long,
    direction: Direction = if (kind in CREDITS) Direction.CREDIT else Direction.DEBIT,
    category: String? = null,
    counterparty: String? = null,
    merchant: String? = null,
) = Transaction(
    id = id,
    instrumentId = instrument.id,
    kind = kind,
    amount = inr(paise),
    direction = direction,
    occurredAt = LocalDateTime.parse(if (' ' in on) on.replace(' ', 'T') + ":00" else "${on}T12:00:00").toInstant(IST),
    merchantId = merchant,
    counterparty = counterparty,
    categoryId = category,
    refNo = null,
    balanceAfter = null,
    confidence = 1f,
    note = null,
)

private val CREDITS = setOf(TxnKind.INCOME, TxnKind.REFUND, TxnKind.REVERSAL)

fun refundOf(refund: String, purchase: String) = TxnLink(refund, purchase, LinkType.REFUND_OF)

fun pair(debit: String, credit: String) = TxnLink(debit, credit, LinkType.TRANSFER_PAIR)

fun snapshot(
    transactions: List<Transaction>,
    links: List<TxnLink> = emptyList(),
    cycles: List<CardCycle> = emptyList(),
) = LedgerSnapshot(ALL_INSTRUMENTS, transactions, links, cycles, Currency.INR)

fun date(text: String): LocalDate = LocalDate.parse(text)

val JANUARY = DateRange.month(2026, kotlinx.datetime.Month.JANUARY)
val FEBRUARY = DateRange.month(2026, kotlinx.datetime.Month.FEBRUARY)
