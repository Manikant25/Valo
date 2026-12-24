package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.regions.ActiveRegions

/**
 * What a message says about the instrument it describes, beyond the extracted fields: which
 * issuer sent it (from the SMS sender header) and what kind of instrument the text names.
 */
internal object MessageHints {

    /** Segments of an Android package name that never name the app (the packs add their rails' names). */
    private val PACKAGE_NOISE = setOf("com", "in", "co", "net", "org", "app", "android", "mobile")

    private val WORD = Regex("""[A-Za-z]{3,}""")

    /** How much of a sender code is compared with the issuer's name. */
    private const val CODE_PREFIX = 3

    /** First match wins, so the more specific phrases come first. */
    private val TYPE_CUES: List<Pair<Regex, InstrumentType>> = listOf(
        cue("""credit\s*card""") to InstrumentType.CREDIT_CARD,
        cue("""debit\s*card""") to InstrumentType.DEBIT_CARD,
        // HDFC prints its credit cards as "HDFC Bank Card x1049" and writes to its "Cardmember".
        cue("""bank\s+card|card\s*member|card\s+ending""") to InstrumentType.CREDIT_CARD,
        // Only a credit card has a limit: "Spent Card no. XX1049 … Avl Lmt INR 12,300".
        cue("""(?:avl|avail|available)\.?\s*(?:credit\s*)?(?:lmt|limit)""") to InstrumentType.CREDIT_CARD,
        cue("""wallet""") to InstrumentType.WALLET,
        cue("""pay\s*later|postpaid|your\s+(?:[a-z]+\s+)?bill""") to InstrumentType.BNPL,
        cue("""a/c|acct|account""") to InstrumentType.BANK_ACCOUNT,
    )

    private fun cue(pattern: String) = Regex("""(?<![a-z])(?:$pattern)(?![a-z])""", RegexOption.IGNORE_CASE)

    /**
     * A stable key for the app or issuer behind a message: the SMS sender code an active pack
     * reads, or the app name (`"PayKite"`, `"com.paykite.app"` → `"paykite"`) for notifications.
     */
    fun providerKey(message: RawMessage, regions: ActiveRegions): String =
        regions.senderCode(message.sender)?.lowercase() ?: appKey(message.sender.trim(), message.sourceType, regions)

    private fun appKey(sender: String, sourceType: SourceType, regions: ActiveRegions): String {
        val packageSegment = if (sourceType == SourceType.NOTIFICATION && '.' in sender) {
            sender.split('.').map(Counterparty::compact)
                .filter { it !in PACKAGE_NOISE && it !in regions.handleNoise }
                .maxByOrNull { it.length }
        } else {
            null
        }
        return packageSegment?.ifEmpty { null } ?: Counterparty.compact(sender)
    }

    /**
     * The instrument type the message text names, ignoring the merchant text: "paid to Kestrel
     * Bank Credit Card from Zenora Bank A/c" is an account debit, not a card one.
     */
    fun instrumentType(body: String, merchant: String?, regions: ActiveRegions): InstrumentType? {
        val text = withoutPayee(body, merchant)
        return cues(regions).firstOrNull { (regex, _) -> regex.containsMatchIn(text) }?.second
    }

    /** [TYPE_CUES] with the packs' stored-value names ("UPI Lite") before the wallet cue: specific phrases first. */
    private fun cues(regions: ActiveRegions): List<Pair<Regex, InstrumentType>> {
        if (regions.storedValues.isEmpty()) return TYPE_CUES
        val at = TYPE_CUES.indexOfFirst { it.second == InstrumentType.WALLET }
        val stored = regions.storedValues.map { it.textCue to InstrumentType.UPI_LITE }
        return TYPE_CUES.take(at) + stored + TYPE_CUES.drop(at)
    }

    /**
     * The one of [candidates] whose issuer code the text names in words: SMS sender codes
     * abbreviate the bank's name ("KSTRBK" → "Kestrel Bank"), so a word starting with the code's
     * first letter that contains its first three letters in order names it. Used only when the
     * message prints no number ("From Amberline Bank RuPay Credit Card").
     */
    fun issuerNamed(body: String, merchant: String?, candidates: List<Instrument>): Instrument? {
        val words = WORD.findAll(withoutPayee(body, merchant)).map { it.value.lowercase() }.toList()
        return candidates.filter { instrument ->
            val code = instrument.issuer?.lowercase()?.take(CODE_PREFIX)?.takeIf { it.length == CODE_PREFIX }
            code != null && words.any { it.first() == code.first() && it.containsInOrder(code) }
        }.singleOrNull()
    }

    /** Whether [code] abbreviates [name] the way SMS sender codes do: `pcktly` → `pocketly`, `ltrlne` → `laterlane`. */
    fun abbreviates(code: String, name: String): Boolean =
        code.isNotEmpty() && name.isNotEmpty() && code.first() == name.first() && name.containsInOrder(code)

    private fun String.containsInOrder(letters: String): Boolean {
        var next = 0
        forEach { if (next < letters.length && it == letters[next]) next++ }
        return next == letters.length
    }

    /**
     * The part of [body] that [instrumentType] and [issuerNamed] read: the text without the payee,
     * each digit replaced by `#`. Neither reads digits (a cue never spans one, a word is letters
     * only), so both answer as they do for [body].
     */
    fun instrumentText(body: String, merchant: String?): String = withoutPayee(body, merchant).replace(DIGIT, "#")

    private val DIGIT = Regex("""\d""")

    private fun withoutPayee(body: String, merchant: String?): String =
        if (merchant.isNullOrBlank()) body else body.replace(merchant, " ", ignoreCase = true)
}
