package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType

/**
 * What a message says about the instrument it describes, beyond the extracted fields: which
 * issuer sent it (from the SMS sender header) and what kind of instrument the text names.
 */
internal object MessageHints {

    /** Indian commercial SMS headers: a two-letter operator/circle prefix, the sender code, an optional type suffix. */
    private val SMS_HEADER = Regex("^[A-Z]{2}-([A-Z0-9]{3,9})(?:-[A-Z])?$")

    /** Segments of an Android package name that never name the app. */
    private val PACKAGE_NOISE = setOf("com", "in", "co", "net", "org", "app", "android", "mobile", "upi")

    private val WORD = Regex("""[A-Za-z]{3,}""")

    /** How much of a sender code is compared with the issuer's name. */
    private const val CODE_PREFIX = 3

    /** First match wins, so the more specific phrases come first. */
    private val TYPE_CUES: List<Pair<Regex, InstrumentType>> = listOf(
        cue("""credit\s*card""") to InstrumentType.CREDIT_CARD,
        cue("""debit\s*card""") to InstrumentType.DEBIT_CARD,
        // HDFC prints its credit cards as "HDFC Bank Card x1049" and writes to its "Cardmember".
        cue("""bank\s+card|card\s*member|card\s+ending""") to InstrumentType.CREDIT_CARD,
        cue("""upi\s+lite""") to InstrumentType.UPI_LITE,
        cue("""wallet""") to InstrumentType.WALLET,
        cue("""pay\s*later|postpaid|your\s+(?:[a-z]+\s+)?bill""") to InstrumentType.BNPL,
        cue("""a/c|acct|account""") to InstrumentType.BANK_ACCOUNT,
    )

    private fun cue(pattern: String) = Regex("""(?<![a-z])(?:$pattern)(?![a-z])""", RegexOption.IGNORE_CASE)

    /** `"CP-ZENBNK-T"` → `"ZENBNK"`; `null` for phone numbers and app senders. */
    fun issuerCode(sender: String): String? = SMS_HEADER.matchEntire(sender.trim())?.groupValues?.get(1)

    /**
     * A stable key for the app or issuer behind a message: the SMS sender code, or the app name
     * (`"PayKite"`, `"com.paykite.app"` → `"paykite"`) for notifications.
     */
    fun providerKey(message: RawMessage): String =
        issuerCode(message.sender)?.lowercase() ?: appKey(message.sender.trim(), message.sourceType)

    private fun appKey(sender: String, sourceType: SourceType): String {
        val packageSegment = if (sourceType == SourceType.NOTIFICATION && '.' in sender) {
            sender.split('.').map(Counterparty::compact).filter { it !in PACKAGE_NOISE }.maxByOrNull { it.length }
        } else {
            null
        }
        return packageSegment?.ifEmpty { null } ?: Counterparty.compact(sender)
    }

    /**
     * The instrument type the message text names, ignoring the merchant text: "paid to Kestrel
     * Bank Credit Card from Zenora Bank A/c" is an account debit, not a card one.
     */
    fun instrumentType(body: String, merchant: String?): InstrumentType? {
        val text = withoutPayee(body, merchant)
        return TYPE_CUES.firstOrNull { (regex, _) -> regex.containsMatchIn(text) }?.second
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

    private fun withoutPayee(body: String, merchant: String?): String =
        if (merchant.isNullOrBlank()) body else body.replace(merchant, " ", ignoreCase = true)
}
