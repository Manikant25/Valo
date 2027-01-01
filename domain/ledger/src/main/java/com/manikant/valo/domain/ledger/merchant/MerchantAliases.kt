package com.manikant.valo.domain.ledger.merchant

import com.manikant.valo.domain.regions.ActiveRegions

/**
 * One printing of a merchant or payee after clean-up: [key] is what printings of the same party
 * share, [display] a readable name for people.
 */
data class PrintedName(
    /** Lower-case letters and digits, without gateway prefixes, handles, references or legal suffixes. */
    val key: String,
    /**
     * Words as people read them: "Udupi Tiffin House" from `UDUPI TIFFIN HOUSE`. A word printed in
     * mixed case keeps it ("QuickBasket", "FASTag"): that is the merchant's own spelling. Words
     * printed all in one case are title-cased. For a UPI ID, its cleaned local part.
     */
    val display: String,
    /** Printed as a UPI ID (`udupitiffin@paykite`). */
    val isVpa: Boolean,
)

/**
 * Alias clean-up: the many ways banks, card networks and UPI apps print one merchant
 * (`AMZN PAY*IN`, `UDUPITIFFINHOU*JPR`, `rzp.udupitiffin@okaxis`, `SAHYOG TEXTILES PVT LTD`,
 * `Swiggy Ref 600210513469`) reduced to a comparable key.
 *
 * - **Payment gateways and aggregators** in front of the name (`RAZORPAY*`, `PAYU*`, `rzp.`,
 *   `paytmqr`) are dropped; for card descriptors the part that names the merchant is kept and city
 *   or country codes after `*` (`*BLR`, `*IN`) are dropped.
 * - **Payment handles** (UPI IDs) keep the local part, without the handle, app noise (`pay`, `ok`,
 *   and the active packs' rail names) and trailing digits (`nehaverma02` → `nehaverma`).
 * - **References** (`Ref 1234`, `#1234`, `ORDER 1234`, long digit runs), instalment prefixes
 *   (`EMI 6/12`) and **legal suffixes** (`PVT LTD`, `LLP`, `INDIA`) are dropped.
 * - **Casing** never matters for the key; the display keeps a word's mixed case (`QuickBasket`).
 *
 * The active region packs add their rails' handle noise and reference words.
 */
class MerchantAliases(regions: ActiveRegions = ActiveRegions.NONE) {

    /** The active packs' words for a business rather than a person ([PersonNames]). */
    val businessWords: Set<String> = regions.businessWords

    private val vpaNoise: Set<String> = VPA_NOISE + regions.handleNoise
    private val gateways: Set<String> = GATEWAYS + regions.gateways
    private val channelPrefixes: Set<String> = gateways + CHANNEL_PREFIXES + regions.channelPrefixes

    /** `Ref 1234`, `ORDER NO: AB12`, `#98431`, or a bare run of five or more digits. */
    private val reference: Regex = run {
        val words = (listOf(REFERENCE_WORDS) + regions.referenceWords.map { it.pattern }).joinToString("|")
        Regex(
            """(?i)\s*(?:""" +
                """\b(?:$words)\b\.?""" +
                """\s*(?:no\.?|id|#)?\s*:?\s*[a-z0-9-]*\d[a-z0-9-]*""" +
                """|#\s*[a-z0-9-]+|\b\d{5,}\b)""",
        )
    }

    fun clean(printed: String): PrintedName? {
        val text = printed.trim()
        if (text.isEmpty()) return null
        val vpa = vpaLocalPart(text)
        return if (vpa != null) fromVpa(vpa) else fromName(text)
    }

    private fun vpaLocalPart(text: String): String? {
        if ('@' !in text || text.any { it.isWhitespace() }) return null
        return text.substringBeforeLast('@').lowercase()
    }

    private fun fromVpa(local: String): PrintedName? {
        val tokens = local.split('.', '-', '_').map { token -> token.trimEnd { it.isDigit() } }
            .filter { it.isNotEmpty() && it !in vpaNoise }
            .dropWhileNotAll { it in channelPrefixes }
        val key = tokens.joinToString("").takeIf { it.isNotEmpty() } ?: return null
        return PrintedName(key = key, display = tokens.joinToString(" ") { it.titleCase() }, isVpa = true)
    }

    private fun fromName(text: String): PrintedName? {
        val named = descriptorName(text, channelPrefixes).replace(INSTALMENT, "")
        val words = reference.replace(named, " ").split(NON_WORD).filter { it.isNotEmpty() }
            .dropWhileNotAll { compact(it) in gateways }
            .toMutableList()
        while (words.size > 1 && compact(words.last()) in LEGAL_SUFFIXES) words.removeAt(words.lastIndex)
        val key = compact(words.joinToString(""))
        if (key.isEmpty()) return null
        val display = words.joinToString(" ") { it.withoutHandleDigits().readable() }
        return PrintedName(key = key, display = display, isVpa = false)
    }

    companion object {

        /** Payment gateways: never the merchant, wherever they are printed (the packs add their region's). */
        private val GATEWAYS = setOf("payu", "paypal")

        /**
         * Short gateway codes and app or platform names that only mark a payment channel when they
         * come before `*` in a card descriptor or lead a payment handle (`GOOGLE *YouTube`). As a
         * plain name ("Google Play") they are the merchant. Gateways are channel prefixes too.
         */
        private val CHANNEL_PREFIXES = setOf(
            "pyu", "pp", "sq", "gpay", "googlepay", "amznpay", "amazonpay", "google", "apple", "applecom",
        )

        /** Tokens payment apps add to a handle's local part without naming the payee. */
        private val VPA_NOISE = setOf("pay", "payment", "payments", "ok", "merchant", "mer", "qr", "pos", "ind")

        /** Words printed before a reference number; packs add their own. */
        private const val REFERENCE_WORDS = "ref(?:erence)?|txn|order|ord|inv|invoice"

        private val LEGAL_SUFFIXES =
            setOf("pvt", "private", "ltd", "limited", "llp", "inc", "india", "co", "corp", "the")

        private val NON_WORD = Regex("""[^\p{L}\p{N}&]+""")

        /** A card statement's instalment prefix: `EMI 6/12 TRENDORA` is Trendora. */
        private val INSTALMENT = Regex("""^(?i)emi\s+\d+\s*/\s*\d+\s+""")

        /** Up to three letters after `*` is a city or country code (`*BLR`, `*IN`), not the merchant. */
        private const val CITY_CODE_LENGTH = 3

        /** Lower-case letters and digits only. */
        fun compact(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }

        /**
         * A card descriptor's merchant part: `PAYU*SWIGGY` → `SWIGGY`, `UDUPITIFFINHOU*JPR` →
         * `UDUPITIFFINHOU`, `AMZN PAY*IN` → `AMZN PAY`.
         */
        private fun descriptorName(text: String, channelPrefixes: Set<String>): String {
            if ('*' !in text) return text
            val parts = text.split('*').map { it.trim() }.filter { it.isNotEmpty() }
            val named = parts.filterNot { part ->
                compact(part) in channelPrefixes || (part.length <= CITY_CODE_LENGTH && part.all { it.isLetter() })
            }
            return named.firstOrNull() ?: parts.firstOrNull().orEmpty()
        }

        /** Drops leading items that match, unless every item does: then the text is all there is. */
        private fun List<String>.dropWhileNotAll(predicate: (String) -> Boolean): List<String> =
            dropWhile(predicate).ifEmpty { this }

        private fun String.titleCase(): String = lowercase().replaceFirstChar { it.titlecase() }

        private val HANDLE_LOCAL_PART = Regex("""^(\p{L}{3,})\d{5,}$""")

        /**
         * A word of letters then a long run of digits is a UPI ID's local part printed without its
         * handle (`CORNERSHOP52718830`): shown without the digits, as a UPI ID's is (#294). The key
         * keeps them, so merchants group as before.
         */
        private fun String.withoutHandleDigits(): String =
            HANDLE_LOCAL_PART.matchEntire(this)?.groupValues?.get(1) ?: this

        /** Mixed case is the merchant's own spelling and stays; one case throughout is title-cased. */
        private fun String.readable(): String =
            if (any { it.isUpperCase() } && any { it.isLowerCase() }) this else titleCase()
    }
}
