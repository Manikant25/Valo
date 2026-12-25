package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Statement
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Turns everything captured into one ledger whose totals can be trusted:
 * 1. each message's instrument is resolved (and discovered) by the [registry];
 * 2. duplicates across sources merge ([DuplicateMerger]);
 * 3. statement lines attach to what was captured, or become transactions ([StatementMatcher]);
 * 4. kinds are settled and refunds, reversals and transfer legs linked ([KindClassifier]);
 * 5. bill payments are matched to card cycles ([CycleMatcher]);
 * 6. the rates spends abroad were billed at are read from the balances around them ([BilledRates]).
 *
 * What the user said about instruments applies throughout, through the [registry]: merged
 * instruments are one, and whatever happened on an instrument that isn't theirs is left out
 * after duplicates merge (so a notification that only repeats such an SMS goes too).
 *
 * Deterministic: the result depends only on the inputs and the registry's state, never on input
 * order. Amounts are only compared and added as [com.manikant.valo.core.common.money.Money].
 */
class Reconciler(private val registry: InstrumentRegistry, private val config: LedgerConfig = LedgerConfig()) {

    fun reconcile(
        captured: List<CapturedTransaction>,
        statements: List<Statement> = emptyList(),
        cycles: List<CardCycle> = emptyList(),
    ): ReconciledLedger {
        val arrivals = captured.distinctBy {
            it.message.id
        }.sortedWith(compareBy({ it.message.receivedAt }, { it.message.id }))
        val drafts = DuplicateMerger(config).merge(arrivals.map(::observe)).toMutableList()
        drafts.filter { it.instrumentId == null }.forEach { it.assignInstrument(fallbackInstrument(it.instrumentType)) }
        drafts.removeAll { draft -> draft.instrumentId?.let(registry.choices::isNotMine) == true }
        val ownCycles = cycles.filterNot { registry.choices.isNotMine(it.instrumentId) }.map { cycle ->
            registry.instrument(cycle.instrumentId)?.let { cycle.copy(instrumentId = it.id) } ?: cycle
        }
        // Before statements: an account statement prints the payments made with its debit card.
        registry.inferDebitCardFunding()
        val rejected = StatementMatcher(registry, config).attach(statements, drafts)
        val classification = KindClassifier(registry, config).classify(drafts.map { it.toCandidate() }, ownCycles)
        registry.inferCycleDays(ownCycles)
        val ordered = drafts.sortedWith(compareBy({ it.occurredAt }, { it.id }))
        val transactions = ordered.map { it.toTransaction(classification.kinds.getValue(it.id)) }
        val (paidCycles, cycleLinks) = CycleMatcher(
            registry,
            config,
        ).match(transactions, classification.links, ownCycles)
        return ReconciledLedger(
            instruments = registry.instruments,
            transactions = transactions,
            sources = ordered.flatMap { it.sources() },
            links = (classification.links + cycleLinks).sortedWith(
                compareBy({
                    it.fromId
                }, { it.linkType }, { it.toId }),
            ),
            cycles = paidCycles,
            rejectedStatements = rejected,
            printedCounterparties = ordered.associate { it.id to it.counterparties },
            billedRates = BilledRates.learn(
                transactions,
                printedBalances = ordered.associate { it.id to it.messageBalance },
                billed = ordered.associate { it.id to it.billedAmount },
                zone = config.zone,
            ),
        )
    }

    private fun observe(captured: CapturedTransaction): Observation {
        val (message, extraction) = captured
        return Observation(
            sourceType = message.sourceType,
            rawRef = message.id,
            parsedBy = extraction.parsedBy,
            instrument = registry.resolve(message, extraction),
            amount = extraction.amount,
            direction = extraction.direction,
            at = clampToStatedDate(message.receivedAt, extraction.date),
            refNo = extraction.refNo?.trim()?.ifEmpty { null },
            counterparties = listOfNotNull(extraction.merchant?.trim()?.ifEmpty { null }),
            balance = extraction.balance,
            confidence = extraction.confidence,
            kindHint = extraction.kind,
        )
    }

    /**
     * A message can arrive after midnight for a payment made the day before; the date printed in
     * it wins, so the payment stays in its day (and month).
     */
    private fun clampToStatedDate(receivedAt: Instant, stated: LocalDate?): Instant {
        if (stated == null || stated >= receivedAt.toLocalDateTime(config.zone).date) return receivedAt
        return stated.atTime(LAST_HOUR, LAST_MINUTE, LAST_SECOND).toInstant(config.zone)
    }

    /**
     * A notification that names an account or card without its number, whose SMS never arrived:
     * the only instrument of that type, else an unconfirmed placeholder the user resolves.
     */
    private fun fallbackInstrument(type: InstrumentType?): String {
        val wanted = type ?: InstrumentType.BANK_ACCOUNT
        val only = registry.instruments.singleOrNull { it.type == wanted }
        return (only ?: registry.provided(wanted, InstrumentNames.UNKNOWN)).id
    }

    private companion object {
        const val LAST_HOUR = 23
        const val LAST_MINUTE = 59
        const val LAST_SECOND = 59
    }
}
