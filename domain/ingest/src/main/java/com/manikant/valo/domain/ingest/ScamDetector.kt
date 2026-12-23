package com.manikant.valo.domain.ingest

import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.regions.RuleStage

/**
 * The rules-based scam detector (PROJECT §9), shared by the message classifier, the chat's safety
 * gate and K-03 scam check: the active packs' scam rules first, then the generic ones (KYC-block
 * threats, prizes and lotteries, "credited by mistake, return it", disconnection threats,
 * app-install links, remote-access apps, requests to share an OTP, PIN or CVV, customs fees for a
 * parcel, paid tasks, SIM blocks, a PIN to "receive" money, expiring reward points behind a link,
 * guaranteed returns, refunds to "verify" behind a link, arrest threats). A message from a
 * phone number that talks money with a link or a call-back is a scam too: banks send from
 * registered headers. The model never decides this.
 */
class ScamDetector(regions: ActiveRegions = ActiveRegions.NONE) {

    private val rules: List<Pair<String, Regex>> =
        regions.classifierRules.filter { it.stage == RuleStage.SCAM }.map { it.name to it.pattern } + SCAM_RULES

    private val amounts: List<Regex> = regions.amountPatterns

    /** The name of the first rule [text] matches, or null when it has no known scam pattern. */
    fun rule(text: String, fromPhone: Boolean = false): String? {
        val byWords = rules.firstOrNull { (_, pattern) -> pattern.containsMatchIn(text) }?.first
        val asks = LINK.containsMatchIn(text) || CALL.containsMatchIn(text) || amounts.any { it.containsMatchIn(text) }
        return byWords ?: "scam-phone-sender".takeIf { fromPhone && asks }
    }

    companion object {
        /** A link, as scam messages carry them. */
        val LINK =
            Regex("""https?://|www\.|\b[a-z0-9-]+\.(?:example|com|in|net|org|xyz|top|link)/""", RegexOption.IGNORE_CASE)

        private val CALL = words("""call|contact|whatsapp|send""")

        private val SCAM_RULES = listOf(
            "scam-kyc" to words("""kyc""").and(words("""block\w*|suspend\w*|deactivat\w*|update|expire\w*""")),
            "scam-prize" to words("""won|winner|lucky\s+draw|lottery|jackpot|prize"""),
            "scam-wrong-credit" to
                Regex("""by\s+mistake|wrongly\s+credited|wrong\s+transfer""", RegexOption.IGNORE_CASE),
            "scam-disconnection" to Regex(
                """\bdisconnect\w*|(?:connection|electricity|power(?:\s+supply)?)\b[\s\S]{0,40}""" +
                    """\b(?:will\s+be\s+)?(?:cut|discontinued)\b""",
                RegexOption.IGNORE_CASE,
            ),
            // Fees to release a parcel, a courier or "customs" hold: real couriers don't ask by message.
            "scam-parcel" to words("""parcel|package|courier|shipment""")
                .and(words("""customs|clearance|held|on\s+hold""")),
            // Paid tasks: likes, reviews or ratings for money, usually after a deposit.
            "scam-task-job" to words(
                """earn\w*\s+[^\s\d]{0,4}\s?[\d,.]+\s*(?:daily|per\s+day|a\s+day)|work\s+from\s+home|""" +
                    """part[\s-]?time\s+job|like\s+(?:videos|posts|pages)|(?:rate|review)\s+(?:products|hotels)""",
            ),
            "scam-sim" to words("""sim""").and(words("""block\w*|deactivat\w*|upgrade|5g""")),
            // Money is never received by entering a PIN: a PIN only ever pays.
            "scam-pin-to-receive" to Regex(
                """^(?![\s\S]*\b(?:never|no\s+need|don't|do\s+not|not\s+need)\b[^.]{0,30}\bpin\b)""" +
                    """(?=[\s\S]*\b(?:enter|type|put)\s+(?:your\s+|my\s+|the\s+)?(?:[a-z]+\s+)?pin\b)""" +
                    """(?=[\s\S]*\b(?:receive|claim|get\s+(?:the\s+)?money))""",
                RegexOption.IGNORE_CASE,
            ),
            "scam-reward-points" to words("""(?:reward|loyalty)\s+points?""").and(words("""expir\w*|redeem\w*"""))
                .and(LINK),
            "scam-investment" to words(
                """double\s+your\s+money|guaranteed\s+(?:returns?|profits?|income)|\d{2,4}\s*%\s+(?:returns?|profit)""",
            ),
            // Banks refund on their own; one that must be "verified" behind a link is a lure.
            "scam-refund-link" to words("""refund""").and(words("""verify|update|confirm""")).and(LINK),
            "scam-arrest" to words("""arrest\w*|warrant|digital\s+arrest"""),
            "scam-install" to words("""install|download""").and(words("""app|apk""")),
            "scam-remote-access" to words("""anydesk|teamviewer|quicksupport|screen\s*share"""),
            "scam-share-secret" to Regex(
                """(?<!never |not |n't |don't )(?:share|tell|send)\s+(?:the|your|us)?\s*""" +
                    """(?:otp|pin|cvv)\s+(?:to|with)""",
                RegexOption.IGNORE_CASE,
            ),
        )
    }
}

/** [pattern] as whole words in any script, without case. */
internal fun words(pattern: String) = Regex("""(?<![\p{L}\d])(?:$pattern)(?![\p{L}\d])""", RegexOption.IGNORE_CASE)

/**
 * Matches when the text has both patterns, in any order. Anchored at the start (`\A`) so a search
 * checks the two lookaheads once, not again at every position: unanchored, each rule scanned the
 * rest of the message from every character, and chained rules nested that.
 */
internal fun Regex.and(other: Regex): Regex {
    val first = this
    return Regex("""\A(?=[\s\S]*(?:${first.pattern}))(?=[\s\S]*(?:${other.pattern}))""", RegexOption.IGNORE_CASE)
}
