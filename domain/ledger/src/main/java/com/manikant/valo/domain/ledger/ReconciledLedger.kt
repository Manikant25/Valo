package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.TxnSource
import com.manikant.valo.core.model.fx.FxRate

/** The reconciled ledger: one transaction per money movement, with where each came from and how they relate. */
data class ReconciledLedger(
    val instruments: List<Instrument>,
    /** Sorted by time, then id. */
    val transactions: List<Transaction>,
    val sources: List<TxnSource>,
    /**
     * Transfer pairs (debit → credit), reversals, refunds and bill payments. A
     * [com.manikant.valo.core.model.LinkType.BILL_PAYMENT_FOR_CYCLE] link points at a [CardCycle.key].
     */
    val links: List<TxnLink>,
    /** The input cycles with [CardCycle.paid] recomputed from the matched payments. */
    val cycles: List<CardCycle>,
    /** Statements that don't balance or name no instrument; none of their lines were used. */
    val rejectedStatements: List<String>,
    /** Transaction id → the merchant or payee as each source printed it, for the merchant resolver. */
    val printedCounterparties: Map<String, List<String>>,
    /** Rates the user's own instruments billed spends abroad at, from their alerts ([BilledRates]). */
    val billedRates: List<FxRate> = emptyList(),
)

/** A stable id for a card cycle, used as the target of bill-payment links: `cycle:<instrument>:<statement date>`. */
val CardCycle.key: String get() = "cycle:$instrumentId:$statementDate"
