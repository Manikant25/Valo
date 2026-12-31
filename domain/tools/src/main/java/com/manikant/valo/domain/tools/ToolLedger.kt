package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Goal
import com.manikant.valo.domain.engines.BalanceAnchor
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.Payday
import com.manikant.valo.domain.engines.PaydayDetector
import com.manikant.valo.domain.engines.SetAsides
import com.manikant.valo.domain.ledger.merchant.BillKinds
import com.manikant.valo.domain.ledger.merchant.Categories
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month

/**
 * Everything the tools read for one question: the reconciled ledger, today in the user's time
 * zone, and the user's own inputs. Built by the data layer; the tools never change it.
 */
data class ToolLedger(
    val snapshot: LedgerSnapshot,
    /** Today in [LedgerSnapshot.zone]; every range ends or starts from it. */
    val today: LocalDate,
    /** How amounts are written for the user (grouping); results carry display strings in it. */
    val style: NumberingStyle,
    /** The detected or confirmed payday; detected from the ledger when not given. */
    val payday: Payday? = PaydayDetector(snapshot).detect(),
    /** Known balances of accounts, wallets and cash (statements, balance messages, the user). */
    val balanceAnchors: List<BalanceAnchor> = emptyList(),
    /** Known card and BNPL balances (statement balances). */
    val owedAnchors: List<BalanceAnchor> = emptyList(),
    val goals: List<Goal> = emptyList(),
    /** Instrument and payee ids → the names the user knows (their labels, the merchant dictionary). */
    val names: Map<String, String> = emptyMap(),
    /** Former merchant ids → the id now ([AssistantLedger.Resolved.merchantAliases]). */
    val merchantAliases: Map<String, String> = emptyMap(),
    /** The month the region's financial year starts in; January (the calendar year) without a region. */
    val financialYearStart: Month = Month.JANUARY,
    /**
     * Bill payees' merchant ids → the kind of bill they send ([BillKinds]): "electricity" for
     * City Power Board. Only payees whose payments are bills and utilities ([AssistantLedger.billKinds]).
     */
    val billKinds: Map<String, String> = emptyMap(),
    /** The goals' savings and the safety buffer safe-to-spend keeps back (#243 QA-16). */
    val setAsides: SetAsides = SetAsides.NONE,
)

/**
 * The categories the user made by tagging payees ("gym", "vegetable_seller") that the ledger's
 * transactions carry ([Categories.isUser]). Chat takes them as it takes the v1 categories: in
 * filters, in the questions' words and in the names it writes.
 */
fun ToolLedger.userCategories(): Set<String> =
    snapshot.transactions.mapNotNullTo(HashSet()) { txn -> txn.categoryId?.takeIf(Categories::isUser) }

/** Every category a filter can name over this ledger: the v1 ones and the user's ([userCategories]). */
fun ToolLedger.categories(): Set<String> = Categories.ALL.toSet() + userCategories()
