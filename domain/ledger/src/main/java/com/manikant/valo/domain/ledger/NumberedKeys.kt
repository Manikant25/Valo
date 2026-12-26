package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.domain.regions.ActiveRegions

/**
 * What tells numbered instruments apart (#243 QA-14): the last 4 digits, the issuer (the SMS
 * sender code) and the kind, a credit card or an account. Two banks' accounts ending in the same
 * digits, or a bank's account and credit card that do, are two instruments.
 */
internal object NumberedKeys {

    /** The plain `i-1234` first, then the ids later instruments with the same digits got, shortest first. */
    private val ORDER = compareBy<Instrument>({ it.id.length }, { it.id })

    /** Those of [instruments] ending in [last4], in [ORDER]. */
    fun withDigits(last4: String, instruments: Collection<Instrument>): List<Instrument> =
        instruments.filter { it.last4 == last4 }.distinctBy { it.id }.sortedWith(ORDER)

    /**
     * The one of [sameDigits] a message from [code] (stored as [name]) naming [type] is about:
     * the same issuer (either unknown fits; the very same one first) and the same kind; `null` for
     * a new instrument. [isGuessed] says an instrument's type was only guessed, so it fits any.
     */
    fun pick(
        sameDigits: List<Instrument>,
        code: String?,
        name: String?,
        type: InstrumentType,
        typeStated: Boolean,
        isGuessed: (String) -> Boolean,
    ): Instrument? {
        val fits = sameDigits.filter { sameIssuer(it, code, name) && sameKind(it, type, typeStated, isGuessed(it.id)) }
        return fits.firstOrNull { code != null && it.issuer != null } ?: fits.firstOrNull()
    }

    /** Either issuer unknown, or the same one: [code] is the sender code, [name] what it is stored as. */
    private fun sameIssuer(known: Instrument, code: String?, name: String?): Boolean {
        val stored = known.issuer
        return stored == null || code == null ||
            stored.equals(name, ignoreCase = true) || stored.equals(code, ignoreCase = true)
    }

    /**
     * A credit card is never an account (a debit card goes with the account it draws on). A type
     * only guessed fits either, and so does one the user confirmed: they corrected it, so messages
     * that call it otherwise are about it all the same.
     */
    private fun sameKind(known: Instrument, type: InstrumentType, typeStated: Boolean, guessed: Boolean): Boolean =
        !typeStated || guessed || known.confirmedByUser ||
            (known.type == InstrumentType.CREDIT_CARD) == (type == InstrumentType.CREDIT_CARD)

    /** `i-1234`, else with the issuer (`i-1234-zenbnk`), else with the type too, else numbered; never [taken]. */
    fun freeId(last4: String, issuer: String?, type: InstrumentType, taken: Set<String>): String {
        val issuerPart = issuer?.let(Counterparty::compact)?.ifEmpty { null }
        val typePart = type.name.lowercase().replace('_', '-')
        val tries = listOfNotNull(
            "i-$last4",
            issuerPart?.let { "i-$last4-$it" },
            listOfNotNull("i-$last4", issuerPart, typePart).joinToString("-"),
        )
        return tries.firstOrNull { it !in taken }
            ?: generateSequence(2) { it + 1 }.map { "${tries.last()}-$it" }.first { it !in taken }
    }

    /**
     * For a message without a sender code (an app's notification) whose [last4] several of the
     * user's [instruments] share: the one whose bank the text names ("Zenora Bank A/c XX1234"),
     * else `null`.
     */
    fun namedAmong(
        last4: String,
        instruments: List<Instrument>,
        message: RawMessage,
        extraction: ExtractedTransaction,
        regions: ActiveRegions,
    ): Instrument? = instruments.filter { it.last4 == last4 }
        .takeIf { it.size > 1 && regions.senderCode(message.sender) == null }
        ?.let { MessageHints.issuerNamed(message.body, extraction.merchant, it) }

    /**
     * [known] typed as the card a message now names, when its type was only [guessed], or given
     * the [issuer] it was first seen without ([guessedCode] is the code it was guessed with);
     * `null` when nothing changes. A confirmed instrument keeps what the user gave it.
     */
    @Suppress("LongParameterList") // What the message says about the instrument, and what was guessed.
    fun refined(
        known: Instrument,
        type: InstrumentType,
        issuer: String?,
        typeStated: Boolean,
        guessed: Boolean,
        guessedCode: String?,
        regions: ActiveRegions,
    ): Instrument? {
        val retype = typeStated && type in CARDS && guessed
        val addIssuer = known.issuer == null && issuer != null && !known.confirmedByUser
        val code = issuer ?: guessedCode
        val renamed = InstrumentNames.numbered(
            known.last4.orEmpty(),
            if (retype) type else known.type,
            code,
            code?.let(regions::bankName),
        )
        return if (retype ||
            addIssuer
        ) {
            known.copy(type = renamed.type, issuer = renamed.issuer, label = renamed.label)
        } else {
            null
        }
    }

    private val CARDS = setOf(InstrumentType.CREDIT_CARD, InstrumentType.DEBIT_CARD)
}
