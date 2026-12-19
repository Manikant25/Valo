package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Statement
import com.manikant.valo.domain.engines.BalanceAnchor
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.ingest.MessageNotice
import com.manikant.valo.domain.ledger.CapturedTransaction
import com.manikant.valo.domain.ledger.InstrumentChoices
import com.manikant.valo.domain.ledger.InstrumentRegistry
import com.manikant.valo.domain.ledger.Reconciler
import com.manikant.valo.domain.ledger.merchant.MerchantDictionary
import com.manikant.valo.domain.ledger.merchant.MerchantResolver
import com.manikant.valo.domain.regions.ActiveRegions

/** A statement waiting in the ledger's inputs, with the instrument the user chose for it. */
internal class PendingStatement(val name: String, val statement: Statement, val target: StatementTarget)

/** Everything the ledger is rebuilt from. */
internal class LedgerInputs(
    val captured: List<CapturedTransaction>,
    /** Card statement notices, with the message that announced each: they become the card cycles. */
    val cardStatements: List<Pair<RawMessage, MessageNotice.CardStatement>>,
    val statements: List<PendingStatement>,
    val rules: List<Rule>,
    /** The region packs the messages were read with: sender scheme, bank names, rails, merchant seeds. */
    val regions: ActiveRegions,
    /** What the user decided about instruments: applied on every rebuild. */
    val choices: List<InstrumentChoice> = emptyList(),
)

internal class BuiltLedger(
    val view: LedgerView,
    val statements: List<ImportedStatement>,
    val owedAnchors: List<BalanceAnchor>,
    val rejectedStatements: List<String>,
)

/**
 * Rebuilds the whole ledger from its inputs: the reconciler's result depends only on what was
 * captured, never on the order it arrived in, so a rebuild after each change gives the ledger
 * the app would have had with everything at once. Instrument ids are deterministic too, so a
 * statement's chosen instrument stays valid across rebuilds, and so do the user's instrument
 * choices.
 */
internal object LedgerBuilder {

    /** Builds the ledger with its totals in [homeCurrency], applying the user's instrument choices. */
    fun build(inputs: LedgerInputs, homeCurrency: Currency): BuiltLedger {
        val registry = InstrumentRegistry(regions = inputs.regions, choices = InstrumentChoices(inputs.choices))
        val cycles = inputs.cardStatements.map { (message, notice) ->
            val card = registry.numbered(
                notice.cardLast4,
                InstrumentType.CREDIT_CARD,
                inputs.regions.senderCode(message.sender),
            )
            val unpaid = Money.zero(notice.totalDue.currency)
            CardCycle(card.id, notice.statementDate, notice.dueDate, notice.totalDue, notice.minDue, unpaid)
        }
        val statements = inputs.statements.map { it to it.resolve(registry) }
        val reconciled = Reconciler(registry).reconcile(inputs.captured, statements.map { it.second }, cycles)
        val resolutions = MerchantResolver(MerchantDictionary.of(inputs.regions), inputs.rules).resolveAll(reconciled)
        val view = LedgerView(
            instruments = reconciled.instruments,
            transactions = reconciled.transactions.map { txn ->
                val resolution = resolutions[txn.id] ?: return@map txn
                txn.copy(merchantId = resolution.merchantId, categoryId = resolution.categoryId)
            },
            sources = reconciled.sources,
            links = reconciled.links,
            cycles = reconciled.cycles,
            merchantNames = resolutions.mapNotNull { (id, resolution) -> resolution.displayName?.let { id to it } }
                .toMap(),
            homeCurrency = homeCurrency,
        )
        val rejected = reconciled.rejectedStatements.toSet()
        val summaries = statements.map { (pending, statement) -> summarize(pending, statement, view, rejected) }
        val anchors = statements.filter { it.second.id !in rejected }.mapNotNull { (_, statement) ->
            instrumentOf(statement, view)?.takeIf { it.type in LedgerSnapshot.LIABILITIES }?.let { it to statement }
        }.groupBy({ it.first.id }, { it.second }).map { (instrumentId, own) ->
            val first = own.minBy { it.periodStart }
            // Statements hold money held, so an amount owed is negative there and positive here.
            BalanceAnchor(instrumentId, first.periodStart, -first.openingBalance)
        }
        return BuiltLedger(view, summaries, anchors, reconciled.rejectedStatements)
    }

    private fun PendingStatement.resolve(registry: InstrumentRegistry): Statement = when (val target = target) {
        is StatementTarget.Existing -> statement.copy(instrumentId = target.instrumentId)
        is StatementTarget.New -> statement.copy(instrumentId = registry.provided(target.type, target.issuer).id)
        is StatementTarget.ByNumber -> statement.copy(instrumentLast4 = target.last4 ?: statement.instrumentLast4)
    }

    private fun instrumentOf(statement: Statement, view: LedgerView): Instrument? =
        statement.instrumentId?.let(view::instrument)
            ?: statement.instrumentLast4?.let { last4 -> view.instruments.firstOrNull { it.last4 == last4 } }

    private fun summarize(
        pending: PendingStatement,
        statement: Statement,
        view: LedgerView,
        rejected: Set<String>,
    ): ImportedStatement {
        val transactions = statement.lines.mapNotNull { view.transactionForSource(it.id) }
        val matched = transactions.count { txn -> view.sourcesOf(txn.id).any { it.sourceType != SourceType.STATEMENT } }
        return ImportedStatement(
            id = statement.id,
            name = pending.name,
            instrumentId = instrumentOf(statement, view)?.id,
            instrumentType = pending.target.type,
            periodStart = statement.periodStart,
            periodEnd = statement.periodEnd,
            openingBalance = statement.openingBalance,
            closingBalance = statement.closingBalance,
            lines = statement.lines.size,
            matched = matched,
            added = transactions.size - matched,
            rejected = statement.id in rejected,
        )
    }
}
