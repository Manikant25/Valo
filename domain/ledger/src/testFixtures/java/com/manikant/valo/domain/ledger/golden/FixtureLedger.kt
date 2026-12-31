package com.manikant.valo.domain.ledger.golden

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.CapturedTransaction
import com.manikant.valo.domain.ledger.InstrumentRegistry
import com.manikant.valo.domain.ledger.ReconciledLedger
import com.manikant.valo.domain.ledger.Reconciler
import com.manikant.valo.domain.ledger.key

/**
 * A persona's inbox (and, optionally, its statements) run through the [Reconciler] as a perfect
 * extractor would read them, with the maps back to the ground truth that golden tests need.
 */
class FixtureLedger private constructor(
    val fixture: PersonaFixture,
    val ledger: ReconciledLedger,
    /** [com.manikant.valo.domain.ledger.key] of each cycle given to the reconciler → truth cycle id. */
    val cycleIds: Map<String, String>,
    /** Message id or statement line id → the truth transactions it describes. */
    private val truthIdsOfSource: Map<String, List<String>>,
) {
    /** Reconciled transaction id → the truth ids its sources describe. */
    val truthOf: Map<String, Set<String>> = ledger.sources.groupBy { it.transactionId }
        .mapValues { (_, sources) -> sources.flatMap { truthIdsOfSource.getValue(it.rawRef) }.toSet() }

    /** Truth transactions that at least one transaction message or statement line describes. */
    val observed: Set<String> = truthIdsOfSource.values.flatten().toSet()

    /** The truth instrument a discovered one is: same last-4 digits, else the only one of its type without. */
    fun truthInstrumentOf(instrument: Instrument): String? =
        instrument.last4?.let { last4 -> fixture.instruments.firstOrNull { it.last4 == last4 }?.id }
            ?: fixture.instruments.singleOrNull { it.type == instrument.type && it.last4 == null }?.id

    /** The discovered instrument for a truth one, or `null` if the ledger never saw it. */
    fun instrumentFor(truthId: String): Instrument? =
        ledger.instruments.firstOrNull { truthInstrumentOf(it) == truthId }

    companion object {
        /**
         * Reconciles [fixture]'s transaction messages, the card cycles its statement messages
         * announce and [statements]. [kindOf] can hide what only structure should decide. Each
         * transaction message is [read] as a perfect extractor would by default; a caller can read
         * it as the app does instead (tools-cli reads through the region packs' templates).
         */
        fun reconcile(
            fixture: PersonaFixture,
            statements: List<FixtureStatement> = emptyList(),
            kindOf: (TxnKind, Direction) -> TxnKind = { kind, _ -> kind },
            read: (PersonaFixture.FixtureMessage) -> CapturedTransaction = { it.captured(kindOf) },
        ): FixtureLedger {
            val registry = InstrumentRegistry(regions = INDIA)
            val cycleIds = mutableMapOf<String, String>()
            val cycles = fixture.messages.filter { it.messageClass == "statement" }.map { message ->
                val truth = fixture.cycles.first { it.id == message.relatedIds.single() }
                val last4 = fixture.instruments.first { it.id == truth.instrumentId }.last4!!
                val card = registry.numbered(last4, InstrumentType.CREDIT_CARD, INDIA.senderCode(message.sender))
                CardCycle(
                    instrumentId = card.id,
                    statementDate = truth.statementDate,
                    dueDate = truth.dueDate,
                    totalDue = truth.totalDue,
                    minDue = truth.minDue,
                    paid = Money.zero(truth.paid.currency),
                ).also { cycleIds[it.key] = truth.id }
            }
            val imported = statements.map { statement ->
                // A BNPL account has no number: the user picks it when importing its statement.
                val picked = statement.takeIf { it.last4 == null }?.let { registry.provided(it.type, it.issuerName).id }
                statement.toStatement(picked)
            }
            val messages = fixture.messages.filter { it.isTransaction }
            val ledger = Reconciler(registry).reconcile(messages.map(read), imported, cycles)
            val sources = messages.associate { it.id to it.ledgerIds } +
                statements.flatMap { it.lines }.associate { it.id to listOf(it.truthId) }
            return FixtureLedger(fixture, ledger, cycleIds, sources)
        }
    }
}
