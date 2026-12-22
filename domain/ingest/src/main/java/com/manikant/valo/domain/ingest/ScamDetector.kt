package com.manikant.valo.domain.ingest

import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.regions.RuleStage

/**
 * The rules-based scam detector (PROJECT §9), shared by the message classifier, the chat's safety
 * gate and K-03 scam check: the active packs' scam rules first, then the generic ones (KYC-block
 * threats, prizes and lotteries, "credited by mistake, return it", disconnection threats,
 * app-install links, remote-access apps, requests to share an OTP, PIN or CVV). A message from a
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
            "scam-disconnection" to words("""disconnect\w*"""),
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

/** Matches when the text has both patterns, in any order. */
internal fun Regex.and(other: Regex): Regex {
    val first = this
    return Regex("""(?=[\s\S]*(?:${first.pattern}))(?=[\s\S]*(?:${other.pattern}))""", RegexOption.IGNORE_CASE)
}
