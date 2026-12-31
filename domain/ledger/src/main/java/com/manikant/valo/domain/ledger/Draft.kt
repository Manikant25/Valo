package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnSource
import kotlin.time.Instant

/** One source's reading of a money movement: a message's extracted fields or a statement line. */
internal data class Observation(
    val sourceType: SourceType,
    val rawRef: String,
    val parsedBy: ParsedBy,
    val instrument: InstrumentMatch,
    val amount: Money,
    val direction: Direction,
    /** When it happened as far as this source can tell. */
    val at: Instant,
    val refNo: String?,
    /** The payee or payer as printed: a message's merchant, or a statement narration's UPI ID and name. */
    val counterparties: List<String>,
    val balance: Money?,
    val confidence: Float,
    val kindHint: TxnKind,
)

/** A transaction being assembled from one or more [Observation]s of the same movement. */
internal class Draft(val id: String, first: Observation) {

    private val observations = mutableListOf(first)

    /** Set once every message is merged, when an id-less notification falls back to its type. */
    var instrumentId: String? = first.instrument.instrumentId
        private set

    val amount: Money = first.amount
    val direction: Direction = first.direction

    val sourceTypes: Set<SourceType> get() = observations.map { it.sourceType }.toSet()

    /** The type of the resolved instrument, or the type the text named. */
    val instrumentType: InstrumentType?
        get() = observations.firstOrNull { it.instrument.instrumentId != null }?.instrument?.type
            ?: observations.firstNotNullOfOrNull { it.instrument.type }

    /** Message times win over a statement's date-only line. */
    val occurredAt: Instant
        get() = observations.filter { it.sourceType != SourceType.STATEMENT }.ifEmpty { observations }.minOf { it.at }

    val refNo: String? get() = observations.firstNotNullOfOrNull { it.refNo }

    /** The balances its sources printed after it. */
    val balances: List<Money> get() = observations.mapNotNull { it.balance }

    val counterparties: List<String> get() = observations.flatMap { it.counterparties }.distinct()

    /** The most specific hint any source gave: "bill payment" beats "purchase". */
    val kindHint: TxnKind
        get() = hintSource.kindHint

    /** The source [kindHint] comes from. */
    private val hintSource: Observation
        get() = observations.firstOrNull { it.kindHint !in GENERIC_KINDS } ?: observations.first()

    fun add(observation: Observation) {
        observations += observation
        if (instrumentId == null) instrumentId = observation.instrument.instrumentId
    }

    fun gapTo(observation: Observation) = observations.minOf { (it.at - observation.at).absoluteValue }

    fun assignInstrument(id: String) {
        check(instrumentId == null) { "draft $id already has an instrument" }
        instrumentId = id
    }

    fun toCandidate() = TxnCandidate(
        id = id,
        instrumentId = checkNotNull(instrumentId) { "draft $id has no instrument" },
        amount = amount,
        direction = direction,
        occurredAt = occurredAt,
        refNo = refNo,
        counterparties = counterparties,
        kindHint = kindHint,
        hintByModel = hintSource.parsedBy == ParsedBy.LLM,
    )

    fun toTransaction(kind: TxnKind) = Transaction(
        id = id,
        instrumentId = checkNotNull(instrumentId) { "draft $id has no instrument" },
        kind = kind,
        amount = amount,
        direction = direction,
        occurredAt = occurredAt,
        merchantId = null,
        counterparty = counterparties.firstOrNull(Counterparty::isVpa) ?: counterparties.firstOrNull(),
        categoryId = null,
        refNo = refNo,
        balanceAfter = observations.firstNotNullOfOrNull { it.balance }?.takeIf { it.currency == amount.currency },
        confidence = observations.maxOf { it.confidence },
        note = null,
    )

    /**
     * The balance a message printed with this movement, in the instrument's currency whatever the
     * amount is in (a card's available limit after a spend abroad); never a statement's, whose
     * balance column may count what is owed instead. For [BilledRates].
     */
    val messageBalance: Money?
        get() = observations.firstNotNullOfOrNull { it.balance.takeIf { _ -> it.sourceType != SourceType.STATEMENT } }

    /**
     * What a spend in another currency cost in its instrument's: the amount the statement line
     * matched to it billed ([StatementMatcher]), or `null` when none did.
     */
    val billedAmount: Money?
        get() = observations.firstOrNull {
            it.sourceType == SourceType.STATEMENT &&
                it.amount.currency != amount.currency
        }
            ?.amount

    fun sources(): List<TxnSource> = observations.map { TxnSource(id, it.sourceType, it.rawRef, it.parsedBy) }

    private companion object {
        val GENERIC_KINDS = setOf(TxnKind.PURCHASE, TxnKind.INCOME)
    }
}
