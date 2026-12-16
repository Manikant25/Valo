package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.domain.regions.ActiveRegions

/** Which instrument a message describes: an id when the registry could tell, else just the type the text names. */
data class InstrumentMatch(val instrumentId: String?, val type: InstrumentType?)

/**
 * The user's money map: every account, card, UPI handle, wallet and BNPL account seen in their
 * messages, plus cash. Instruments are discovered from account and card last-4 digits, the SMS
 * sender header (the issuer) and what the text names ("UPI Lite", "Credit Card"), and stay
 * unconfirmed (`confirmedByUser = false`) until the user confirms and labels them.
 *
 * Discovery is deterministic: the same messages in the same order give the same ids. Not
 * thread-safe; the ledger runs on one coroutine.
 */
class InstrumentRegistry(
    known: Collection<Instrument> = emptyList(),
    ownerNames: Collection<String> = emptyList(),
    /** The region packs the user has on: sender scheme, bank names and rails for discovery and kinds. */
    val regions: ActiveRegions = ActiveRegions.NONE,
) {

    private val byId = LinkedHashMap<String, Instrument>()
    private val log = EvidenceLog(regions)

    /** The user's own names and payees that pay into their instruments. */
    val ownParties = OwnParties(ownerNames)

    init {
        known.forEach { require(byId.put(it.id, it) == null) { "duplicate instrument id ${it.id}" } }
    }

    /** Every instrument, confirmed or not, sorted by id. */
    val instruments: List<Instrument> get() = byId.values.sortedBy { it.id }

    fun instrument(id: String): Instrument? = byId[id]

    fun evidence(id: String): InstrumentEvidence? = byId[id]?.let(log::of)

    /** What the confirm-and-label screen lists: discovered instruments the user hasn't confirmed. */
    fun awaitingConfirmation(): List<InstrumentEvidence> = instruments.filter { !it.confirmedByUser }.map(log::of)

    /**
     * The instrument [extraction] describes, discovering it on first sight. A message without
     * last-4 digits that names an account or card (a UPI app's "From Zenora Bank A/c") resolves
     * to the one known instrument of that type from the bank it names, else to a type only; the
     * reconciler then takes the instrument from the SMS it duplicates.
     */
    fun resolve(message: RawMessage, extraction: ExtractedTransaction): InstrumentMatch {
        val cue = MessageHints.instrumentType(message.body, extraction.merchant, regions)
        val last4 = extraction.accountLast4
        val found = when {
            last4 != null -> numbered(last4, InstrumentNames.numberedType(cue), regions.senderCode(message.sender))

            cue != null && cue in InstrumentNames.PROVIDED_TYPES -> provided(
                cue,
                MessageHints.providerKey(message, regions),
            )

            cue != null -> MessageHints.issuerNamed(
                message.body,
                extraction.merchant,
                byId.values.filter {
                    it.type ==
                        cue
                },
            )

            else -> null
        }
        found?.let { log.record(it.id, message) }
        return InstrumentMatch(found?.id, found?.type ?: cue)
    }

    /**
     * The account or card ending in [last4], discovered as [type] if new. Also used for card
     * statements, whose cycles name the card by its last-4 digits.
     */
    fun numbered(last4: String, type: InstrumentType, issuer: String? = null): Instrument =
        byId.values.firstOrNull { it.last4 == last4 }
            ?: add(InstrumentNames.numbered(last4, type, issuer, issuer?.let(regions::bankName)))

    /**
     * The UPI Lite, wallet, BNPL account or UPI handle of [provider] (an app or issuer key, or the
     * UPI ID for a handle), or cash. A user has one UPI Lite and one cash, whatever names it.
     */
    fun provided(type: InstrumentType, provider: String): Instrument {
        val key = if (type == InstrumentType.UPI_HANDLE) provider.lowercase() else Counterparty.compact(provider)
        val sameType = byId.values.filter { it.type == type }
        val existing = sameType.firstOrNull { InstrumentNames.providerOf(it) == key }
            ?: sameType.firstOrNull { sameProvider(InstrumentNames.providerOf(it), key, type) }
            ?: sameType.singleOrNull()?.takeIf { type == InstrumentType.UPI_LITE || type == InstrumentType.CASH }
        return existing ?: add(InstrumentNames.provided(type, key, InstrumentNames.storedValueLabel(regions)))
    }

    /**
     * Record that [fundedBy] pays for [id] (a UPI Lite topped up from an account, a handle linked
     * to an account). Ignored for confirmed instruments and ones whose funding is already known.
     */
    fun inferFundedBy(id: String, fundedBy: String) {
        val current = byId[id] ?: return
        val settled = current.confirmedByUser || current.fundedBy != null
        if (settled || id == fundedBy || fundedBy !in byId) return
        byId[id] = current.copy(fundedBy = fundedBy)
    }

    /** A debit card is funded by its issuer's account, when the user has exactly one account there. */
    fun inferDebitCardFunding() {
        byId.values.filter { it.type == InstrumentType.DEBIT_CARD && it.issuer != null }.forEach { card ->
            byId.values.singleOrNull { it.type == InstrumentType.BANK_ACCOUNT && it.issuer == card.issuer }
                ?.let { inferFundedBy(card.id, it.id) }
        }
    }

    /** A card's statement and due days, from its latest cycle. Confirmed instruments keep what the user set. */
    fun inferCycleDays(cycles: Collection<CardCycle>) {
        cycles.groupBy { it.instrumentId }.forEach { (id, own) ->
            val current = byId[id]?.takeUnless { it.confirmedByUser } ?: return@forEach
            val latest = own.maxBy { it.statementDate }
            byId[id] = current.copy(statementDay = latest.statementDate.day, dueDay = latest.dueDate.day)
        }
    }

    /** The user confirmed [id], possibly correcting its label, type or funding. */
    fun confirm(id: String, label: String, type: InstrumentType? = null, fundedBy: String? = null): Instrument {
        val current = requireNotNull(byId[id]) { "unknown instrument $id" }
        require(fundedBy == null || fundedBy in byId) { "unknown funding instrument $fundedBy" }
        val confirmed = current.copy(
            label = label,
            type = type ?: current.type,
            fundedBy = fundedBy ?: current.fundedBy,
            confirmedByUser = true,
        )
        byId[id] = confirmed
        return confirmed
    }

    private fun add(instrument: Instrument): Instrument {
        byId[instrument.id] = instrument
        return instrument
    }
}

/** The app name and the SMS sender code of one provider ("Pocketly", "PCKTLY") are the same provider. */
private fun sameProvider(known: String?, key: String, type: InstrumentType): Boolean =
    known != null && type != InstrumentType.UPI_HANDLE &&
        (MessageHints.abbreviates(known, key) || MessageHints.abbreviates(key, known))
