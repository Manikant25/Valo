package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.profile.OwnerNames
import com.manikant.valo.core.database.StoredLedger
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.domain.engines.BalanceAnchor
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.ingest.MessageNotice
import com.manikant.valo.domain.ledger.CapturedTransaction
import com.manikant.valo.domain.ledger.InstrumentChoices
import com.manikant.valo.domain.ledger.InstrumentRegistry
import com.manikant.valo.domain.ledger.LedgerConfig
import com.manikant.valo.domain.ledger.OwnNameQuestions
import com.manikant.valo.domain.ledger.Reconciler
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.tools.AssistantLedger
import kotlinx.datetime.TimeZone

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
    /**
     * The zone the ledger reads dates in now: a printed date becomes an instant in it, and days,
     * months and cycles are worked out in it ([com.manikant.valo.core.data.time.TimeZoneSource]).
     */
    val zone: TimeZone,
    /** What the user decided about instruments: applied on every rebuild. */
    val choices: List<InstrumentChoice> = emptyList(),
    /** The stored ledger the session started from: kept where the rest doesn't reproduce it ([CarriedLedger]). */
    val carried: StoredLedger = StoredLedger.EMPTY,
    /**
     * Messages read again that moved no money (noise, a notice, dismissed by the user): a carried
     * transaction from one of them goes, as the pipeline reads it now.
     */
    val notMoney: Set<String> = emptySet(),
    /**
     * The user's own names (the profile's, and the payees they answered about): a payment to one
     * of them, as a bank prints it, is a transfer to their own account, not spending (#294).
     */
    val owners: OwnerNames = OwnerNames.NONE,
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
 * choices. What a stored ledger holds that the inputs no longer reproduce is kept ([CarriedLedger]).
 */
internal object LedgerBuilder {

    /** Builds the ledger with its totals in [homeCurrency], applying the user's instrument choices. */
    fun build(inputs: LedgerInputs, homeCurrency: Currency): BuiltLedger {
        val registry = InstrumentRegistry(
            ownerNames = inputs.owners.profile,
            regions = inputs.regions,
            choices = InstrumentChoices(inputs.choices),
        )
        // What the user said wins over anything a transfer would teach: refusals first.
        inputs.owners.refused.forEach(registry.ownParties::refuse)
        inputs.owners.confirmed.forEach(registry.ownParties::confirm)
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
        val reconciled = Reconciler(registry, LedgerConfig(zone = inputs.zone))
            .reconcile(inputs.captured, statements.map { it.second }, cycles)
        // Merchants and owed anchors as the assistant's evals build them too (AssistantLedger).
        val resolved = AssistantLedger.resolve(reconciled, inputs.regions, inputs.rules, inputs.zone)
        val built = LedgerView(
            instruments = resolved.ledger.instruments,
            transactions = resolved.ledger.transactions,
            sources = resolved.ledger.sources,
            links = resolved.ledger.links,
            cycles = resolved.ledger.cycles,
            merchantNames = resolved.merchantNames,
            merchantAliases = resolved.merchantAliases,
            homeCurrency = homeCurrency,
            zone = inputs.zone,
            billedRates = billedRates(resolved.ledger.billedRates, inputs.carried.billedRates),
            ownNameQuestions = OwnNameQuestions.find(
                resolved.ledger.transactions,
                registry.ownParties,
                inputs.zone,
                inputs.regions.businessWords,
            ),
        )
        // Names and tags reach what the carried ledger keeps too: the resolver only sees what was rebuilt.
        val view = CarriedLedger.merge(built, inputs.carried, registry.choices, inputs.notMoney)
            .withStoredNames(inputs.regions, inputs.rules)
            .withTags(inputs.rules)
        val rejected = reconciled.rejectedStatements.toSet()
        val summaries = statements.map { (pending, statement) -> summarize(pending, statement, view, rejected) }
        val anchors = AssistantLedger.owedAnchors(statements.map { it.second }, view.instruments, rejected)
        return BuiltLedger(view, summaries, anchors, reconciled.rejectedStatements)
    }

    /**
     * The rates this build learned, and the stored ones for days it learned none of: those came
     * from messages that may not be here to read again, like the transactions [CarriedLedger] keeps.
     */
    private fun billedRates(fresh: List<FxRate>, carried: List<FxRate>): List<FxRate> {
        val learned = fresh.mapTo(HashSet()) { Triple(it.from, it.to, it.date) }
        return fresh + carried.filter { Triple(it.from, it.to, it.date) !in learned }
    }

    private fun PendingStatement.resolve(registry: InstrumentRegistry): Statement = when (val target = target) {
        is StatementTarget.Existing -> statement.copy(instrumentId = target.instrumentId)

        is StatementTarget.New -> statement.copy(instrumentId = registry.provided(target.type, target.issuer).id)

        is StatementTarget.ByNumber -> statement.copy(
            instrumentLast4 = target.last4 ?: statement.instrumentLast4,
            instrumentType = target.type,
        )

        // Imports turn an added account into a choice and an Existing target; by its number otherwise.
        is StatementTarget.Added -> statement.copy(
            instrumentLast4 = target.last4 ?: statement.instrumentLast4,
            instrumentType = target.type,
        )
    }

    private fun instrumentOf(statement: Statement, view: LedgerView): Instrument? =
        AssistantLedger.instrumentOf(statement, view.instruments)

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
