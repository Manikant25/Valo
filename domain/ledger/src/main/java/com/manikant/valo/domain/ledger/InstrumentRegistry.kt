package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.regions.ActiveRegions

/** Which instrument a message describes: an id when the registry could tell, else just the type the text names. */
data class InstrumentMatch(val instrumentId: String?, val type: InstrumentType?)

/**
 * The user's money map: every account, card, UPI handle, wallet and BNPL account seen in their
 * messages, plus cash. Instruments are discovered from account and card last-4 digits, the SMS
 * sender header (the issuer) and what the text names ("UPI Lite", "Credit Card"), and stay
 * unconfirmed (`confirmedByUser = false`) until the user confirms and labels them.
 *
 * The user's [choices] apply from the start: confirmed instruments keep their label, type and
 * funding, a merged instrument resolves to the one it was merged into, and one marked "not mine"
 * is still recognised (so its messages can be left out) but never listed.
 *
 * Discovery is deterministic: the same messages in the same order give the same ids. Not
 * thread-safe; the ledger runs on one coroutine.
 */
class InstrumentRegistry(
    known: Collection<Instrument> = emptyList(),
    ownerNames: Collection<String> = emptyList(),
    /** The region packs the user has on: sender scheme, bank names and rails for discovery and kinds. */
    val regions: ActiveRegions = ActiveRegions.NONE,
    /** What the user said about instruments; [InstrumentChoices.isNotMine] tells whose messages to leave out. */
    val choices: InstrumentChoices = InstrumentChoices(),
) {

    private val byId = LinkedHashMap<String, Instrument>()

    /** What says a quick-add wasn't cash, with the active packs' rail names. */
    private val notCash = notCash(regions)

    /** Numbered instruments typed as accounts only because nothing said otherwise, with their issuer code. */
    private val guessed = HashMap<String, String?>()
    private val log = EvidenceLog(regions)

    /** The user's own names and payees that pay into their instruments. */
    val ownParties = OwnParties(ownerNames, regions.personTitles)

    init {
        known.forEach { require(byId.put(it.id, it) == null) { "duplicate instrument id ${it.id}" } }
        choices.seeds.forEach { byId.putIfAbsent(it.id, it) }
    }

    /**
     * Every instrument of the user's, confirmed or not, sorted by id. Funding that points at a
     * merged instrument points at the one it was merged into.
     */
    val instruments: List<Instrument>
        get() = byId.values.filterNot { choices.isNotMine(it.id) }.sortedBy { it.id }.map(choices::withFunding)

    /** The instrument [id] is (after merges), unless the user said it isn't theirs. */
    fun instrument(id: String): Instrument? =
        byId[choices.canonicalId(id)]?.takeUnless { choices.isNotMine(it.id) }?.let(choices::withFunding)

    fun evidence(id: String): InstrumentEvidence? = byId[id]?.let(log::of)

    /** What the confirm-and-label screen lists: discovered instruments the user hasn't confirmed. */
    fun awaitingConfirmation(): List<InstrumentEvidence> = instruments.filter { !it.confirmedByUser }.map(log::of)

    /**
     * The instrument [extraction] describes, discovering it on first sight. A message without
     * last-4 digits that names an account or card (a UPI app's "From Zenora Bank A/c") resolves
     * to the one known instrument of that type from the bank it names, else to a type only; the
     * reconciler then takes the instrument from the SMS it duplicates.
     *
     * A quick-add the user typed or said (`QUICK_ADD`) is cash unless its words name something
     * else: a card, an account, a wallet, a bank or one of the active packs' rails ("paid 300 by UPI").
     */
    fun resolve(message: RawMessage, extraction: ExtractedTransaction): InstrumentMatch {
        val cue = MessageHints.instrumentType(message.body, extraction.merchant, regions)
        val last4 = extraction.accountLast4
        val found = when {
            message.sourceType == SourceType.QUICK_ADD && last4 == null && cue == null &&
                !notCash.containsMatchIn(MessageHints.instrumentText(message.body, extraction.merchant)) ->
                provided(InstrumentType.CASH, InstrumentNames.CASH)

            last4 != null -> NumberedKeys.namedAmong(last4, instruments, message, extraction, regions) ?: numbered(
                last4,
                InstrumentNames.numberedType(cue),
                regions.senderCode(message.sender),
                typeStated = cue in STATED_NUMBERED_TYPES,
            )

            cue != null && cue in InstrumentNames.PROVIDED_TYPES -> provided(
                cue,
                MessageHints.providerKey(message, regions),
            )

            cue != null -> MessageHints.issuerNamed(
                message.body,
                extraction.merchant,
                byId.values.filter { it.type == cue && !choices.isNotMine(it.id) },
            )

            else -> null
        }
        found?.let { log.record(it.id, message) }
        return InstrumentMatch(found?.id, found?.type ?: cue)
    }

    /**
     * The account or card ending in [last4], discovered as [type] if new. Also used for card
     * statements, whose cycles name the card by its last-4 digits.
     *
     * The same last 4 digits at two banks, or on an account and a credit card, are two instruments
     * (#243 QA-14, [NumberedKeys]): the first keeps the plain id (`i-1234`), so ids stored before
     * stay valid; another gets the issuer, then the kind, added to it (`i-1234-zenbnk`).
     *
     * A message that names no type ([typeStated] false) discovers an account, but only as a guess:
     * the first message that calls it a card makes it one, whichever comes first. So the type
     * doesn't depend on which alert is read first (a template's or the model's), and a credit
     * card's first alert without a type cue can't turn it into an account whose "balance" is the
     * card's available limit. A confirmed instrument keeps the type the user gave it. One first
     * seen without a sender code (an app's notification) takes its issuer from the bank's SMS.
     */
    fun numbered(last4: String, type: InstrumentType, issuer: String? = null, typeStated: Boolean = true): Instrument {
        val named = InstrumentNames.numbered(last4, type, issuer, issuer?.let(regions::bankName))
        val merged = choices.all.filter { it.mergedInto != null }.map { it.instrument }
        val sameDigits = NumberedKeys.withDigits(last4, byId.values + merged)
        val known = NumberedKeys.pick(sameDigits, issuer, named.issuer, type, typeStated) { it in guessed }
        val refined = known?.takeIf { it.id in byId }?.let {
            NumberedKeys.refined(it, type, issuer, typeStated, it.id in guessed, guessed[it.id], regions)
        }
        val freeId = NumberedKeys.freeId(last4, issuer, type, taken = byId.keys + sameDigits.map { it.id })
        return when {
            known == null -> add(named.copy(id = freeId)).also {
                if (!typeStated && !it.confirmedByUser) guessed[it.id] = issuer
            }

            // Merged away: its id stands for the instrument it was merged into.
            known.id !in byId -> add(known)

            else -> (refined ?: known).also {
                byId[it.id] = it
                when {
                    it.id !in guessed || refined == null -> Unit
                    it.type != known.type -> guessed.remove(it.id)
                    issuer != null -> guessed[it.id] = issuer
                }
            }
        }
    }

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
        val current = byId[choices.canonicalId(id)] ?: return
        val funding = choices.canonicalId(fundedBy)
        val settled = current.confirmedByUser || current.fundedBy != null
        val usable = funding != current.id && funding in byId && !choices.isNotMine(funding)
        if (settled || !usable) return
        byId[current.id] = current.copy(fundedBy = funding)
    }

    /** A debit card is funded by its issuer's account, when the user has exactly one account there. */
    fun inferDebitCardFunding() {
        byId.values.filter { it.type == InstrumentType.DEBIT_CARD && it.issuer != null }.forEach { card ->
            byId.values.filterNot { choices.isNotMine(it.id) }
                .singleOrNull { it.type == InstrumentType.BANK_ACCOUNT && it.issuer == card.issuer }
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

    /**
     * A newly discovered [instrument], unless the user already knows it: one they confirmed (even
     * with another type) or the one they merged it into.
     */
    private fun add(instrument: Instrument): Instrument =
        byId[choices.canonicalId(instrument.id)] ?: byId.getOrPut(instrument.id) { instrument }
}

/** The numbered types a message can name; any other cue (or none) leaves a last-4 a guessed account. */
private val STATED_NUMBERED_TYPES =
    setOf(InstrumentType.BANK_ACCOUNT, InstrumentType.CREDIT_CARD, InstrumentType.DEBIT_CARD)

/** Words in a quick-add that say it wasn't paid in cash, in any region; the packs add their rails' names. */
private val NOT_CASH_WORDS = listOf("card", "cc", "dc", "bnpl", "paylater", "bank", "online", "transfer", "wallet")

/** [NOT_CASH_WORDS] and the active packs' rail names ("UPI", "NEFT"), as whole words. */
private fun notCash(regions: ActiveRegions): Regex {
    val words = NOT_CASH_WORDS + regions.railNames.map { Regex.escape(it.lowercase()) }
    return Regex("""(?<![a-z])(?:${words.joinToString("|")})(?![a-z])""", RegexOption.IGNORE_CASE)
}

/** The app name and the SMS sender code of one provider ("Pocketly", "PCKTLY") are the same provider. */
private fun sameProvider(known: String?, key: String, type: InstrumentType): Boolean =
    known != null && type != InstrumentType.UPI_HANDLE &&
        (MessageHints.abbreviates(known, key) || MessageHints.abbreviates(key, known))
