package com.manikant.valo.domain.ingest

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.text.Senders
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.regions.RuleStage

/** A failed payment or the reversal that undoes one; both are transactions, with these kinds. */
enum class TxnOutcome { FAILED, REVERSAL }

/**
 * What [MessageClassifier] decided, and why.
 *
 * @property rule the name of the rule that fired, for the debug screens and tests.
 * @property outcome set on [MessageClass.TRANSACTION] when the text says the payment failed or
 *   was reversed.
 * @property certain `false` when no rule recognised the message and [MessageClass.OTHER] is a
 *   fallback; only then is the [LlmClassifier] asked.
 * @property mayBeTransaction on an uncertain [MessageClass.OTHER]: the text has a money verb and a
 *   number but no currency marker, so without a model it goes to review instead of being dropped.
 */
data class Classification(
    val messageClass: MessageClass,
    val rule: String,
    val outcome: TxnOutcome? = null,
    val certain: Boolean = true,
    val mayBeTransaction: Boolean = false,
)

/**
 * [extraction] with the kind the text states: a payment it calls failed is a failed debit, one it
 * calls reversed a reversal credit. `null` when the reading has the other direction: that
 * conflict needs the user.
 */
fun Classification.applyOutcome(extraction: ExtractedTransaction): ExtractedTransaction? = when (outcome) {
    null -> extraction
    TxnOutcome.FAILED -> extraction.takeIf { it.direction == Direction.DEBIT }?.copy(kind = TxnKind.FAILED)
    TxnOutcome.REVERSAL -> extraction.takeIf { it.direction == Direction.CREDIT }?.copy(kind = TxnKind.REVERSAL)
}

/** The model-backed fallback for messages no rule recognises. Implemented with the on-device LLM after G1. */
fun interface LlmClassifier {
    /** `null` when the model can't decide. */
    suspend fun classify(message: RawMessage): MessageClass?
}

/**
 * Decides what kind of message a [RawMessage] is with fixed, ordered rules, before any field is
 * extracted. Order matters, and the first rule that fires wins:
 * 1. **Scam** (PROJECT §9): KYC-block threats, prizes and lotteries, "credited by mistake, return
 *    it", disconnection threats, app-install links, requests to share an OTP or PIN, and money
 *    talk with a link or a call-back from a phone number (banks send from registered headers).
 * 2. **OTP**, 3. **collect request**, 4. **mandate** ("will be debited", AutoPay set-up),
 *    5. **statement generated** (statements, dues and bill reminders), 6. **notices** that name an
 *    amount that never moved or that another message already reported: a merchant's "payment not
 *    completed, will be refunded", and the region packs' own (a bank's "sent in error", a fund's
 *    SIP receipt). These move no money, so they are ruled out before the transaction rule.
 * 7. **Transaction**: an amount and a past-tense money verb (debited, credited, spent, paid,
 *    received, withdrawn, refunded, reversed, failed…). Failed and reversed payments are
 *    transactions with an [TxnOutcome].
 * 8. **Balance info**, 9. **promo**, else [MessageClass.OTHER], uncertain (and flagged
 *    [Classification.mayBeTransaction] when it has a money verb and a bare number).
 *
 * Each stage runs the active region packs' rules ([ActiveRegions.classifierRules]) before the
 * generic ones. An amount is one with a currency marker an active pack knows: with no pack, no
 * message is a certain transaction, and every message with a money verb and a number (even one
 * that prints a balance) goes to the model or to review instead of the ledger.
 *
 * A wrong "transaction" is the costly mistake: noise must never reach the ledger. So every
 * noise rule runs first, and the transaction rule needs both an amount and a verb.
 */
class MessageClassifier(regions: ActiveRegions = ActiveRegions.NONE) {

    private val scamRules: List<Pair<String, Regex>> =
        regions.classifierRules.filter { it.stage == RuleStage.SCAM }.map { it.name to it.pattern } + SCAM_RULES

    /** Noise stages in order; in each, the packs' rules first. */
    private val noiseRules: List<NoiseRule> = NOISE_STAGES.flatMap { (stage, messageClass) ->
        regions.classifierRules.filter { it.stage == stage }.map { NoiseRule(it.name, messageClass, it.pattern) } +
            NOISE_RULES.filter { it.messageClass == messageClass }
    }
    private val amounts: List<Regex> = regions.amountPatterns
    private val moneyVerbs: List<Regex> = listOf(MONEY_VERB) + regions.moneyVerbs
    private val reversed: List<Regex> = listOf(REVERSED) + regions.reversalWords

    fun classify(message: RawMessage): Classification {
        val text = message.body.replace(WHITESPACE, " ").trim()
        val scam = scamRule(text, Senders.isPhoneNumber(message.sender))
        val noise = noiseRules.firstOrNull { it.pattern.containsMatchIn(text) }
        val moneyVerb = moneyVerbs.any { it.containsMatchIn(text) }
        return when {
            scam != null -> Classification(MessageClass.SCAM, scam)

            noise != null -> Classification(noise.messageClass, noise.name)

            moneyVerb && hasAmount(text) ->
                Classification(MessageClass.TRANSACTION, "money-verb", outcome(text))

            // No active pack knows the currency's markers, so no number can be read as an amount here:
            // a money verb with any number is for the model or the user, never balance info or noise.
            amounts.isEmpty() && moneyVerb && DIGIT.containsMatchIn(text) ->
                Classification(
                    MessageClass.OTHER,
                    "money-verb-unknown-currency",
                    certain = false,
                    mayBeTransaction = true,
                )

            BALANCE.containsMatchIn(text) -> Classification(MessageClass.BALANCE_INFO, "balance")

            PROMO.containsMatchIn(text) -> Classification(MessageClass.PROMO, "promo")

            moneyVerb && BARE_NUMBER.containsMatchIn(text) ->
                Classification(MessageClass.OTHER, "money-verb-bare-number", certain = false, mayBeTransaction = true)

            else -> Classification(MessageClass.OTHER, "none", certain = false)
        }
    }

    private fun hasAmount(text: String) = amounts.any { it.containsMatchIn(text) }

    private fun scamRule(text: String, fromPhone: Boolean): String? {
        val byWords = scamRules.firstOrNull { (_, pattern) -> pattern.containsMatchIn(text) }?.first
        val asks = LINK.containsMatchIn(text) || CALL.containsMatchIn(text) || hasAmount(text)
        return byWords ?: "scam-phone-sender".takeIf { fromPhone && asks }
    }

    private fun outcome(text: String): TxnOutcome? = when {
        reversed.any { it.containsMatchIn(text) } && !WILL_REVERSE.containsMatchIn(text) -> TxnOutcome.REVERSAL
        FAILED.containsMatchIn(text) -> TxnOutcome.FAILED
        else -> null
    }

    /** One noise rule: its name is the [Classification.rule] it gives. */
    private class NoiseRule(val name: String, val messageClass: MessageClass, val pattern: Regex)

    private companion object {
        val WHITESPACE = Regex("""\s+""")
        val DIGIT = Regex("""\d""")

        fun words(pattern: String) = Regex("""(?<![\p{L}\d])(?:$pattern)(?![\p{L}\d])""", RegexOption.IGNORE_CASE)

        /** A number that could be an amount: not part of a masked account (`X1561`) or a longer token. */
        val BARE_NUMBER = Regex("""(?<![\p{L}\d.,])(?:\d{1,3}(?:,\d{2,3})+|\d{1,9})(?:\.\d{1,2})?(?![\p{L}\d])""")

        val LINK =
            Regex("""https?://|www\.|\b[a-z0-9-]+\.(?:example|com|in|net|org|xyz|top|link)/""", RegexOption.IGNORE_CASE)
        val CALL = words("""call|contact|whatsapp|send""")

        val SCAM_RULES = listOf(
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

        /** The classifier's noise stages, in the order they run, and the class each gives. */
        val NOISE_STAGES = listOf(
            RuleStage.OTP to MessageClass.OTP,
            RuleStage.COLLECT to MessageClass.COLLECT_REQUEST,
            RuleStage.MANDATE to MessageClass.MANDATE,
            RuleStage.STATEMENT to MessageClass.STATEMENT_GENERATED,
            RuleStage.NOTICE to MessageClass.OTHER,
        )

        val NOISE_RULES: List<NoiseRule> = listOf(
            NoiseRule("OTP", MessageClass.OTP, words("""otp|one[\s-]time\s+password|verification\s+code""")),
            NoiseRule(
                "COLLECT",
                MessageClass.COLLECT_REQUEST,
                Regex(
                    """has\s+requested|requested\s+money|collect\s+request|approve\s+or\s+decline""",
                    RegexOption.IGNORE_CASE,
                ),
            ),
            NoiseRule(
                "MANDATE",
                MessageClass.MANDATE,
                Regex(
                    """will\s+be\s+debited|(?:autopay|mandate)\s+(?:set\s*up|registered|created)|""" +
                        """can\s+debit\s+up\s+to""",
                    RegexOption.IGNORE_CASE,
                ),
            ),
            NoiseRule(
                "STATEMENT",
                MessageClass.STATEMENT_GENERATED,
                Regex(
                    """statement\s+generated|statement\s+for\s+your|\bis\s+due\s+on|due\s+date|""" +
                        """(?:total|min(?:imum)?\.?)\s+(?:amt\.?\s+|amount\s+)?due""",
                    RegexOption.IGNORE_CASE,
                ),
            ),
            NoiseRule(
                "PENDING_REFUND",
                MessageClass.OTHER,
                words("""(?:will|would|shall)\s+(?:be|get)\s+refunded|not\s+(?:been\s+)?completed"""),
            ),
        )

        val MONEY_VERB = words(
            """debited|credited|spent|paid|sent|received|withdrawn|transferred|deducted|refunded|refund|""" +
                """reversed|used\s+for|added|billed|failed|payment\s+successful""",
        )

        val REVERSED = words("""reversed|reversal""")
        val WILL_REVERSE = words("""will\s+be\s+(?:auto-)?reversed|auto-reversed""")
        val FAILED = words("""failed|declined|unsuccessful""")

        val BALANCE = words("""avl\.?\s+bal|available\s+balance|balance\s+(?:is|as\s+on)|bal(?:ance)?\s+in\s+your""")
        val PROMO = words(
            """pre-?approved|cashback|offer|t&c\s+apply|congrat\w*|reply\s+yes|limit\s+can\s+be\s+increased|""" +
                """get\s+funds|apply\s+now|discount|voucher""",
        )

        fun Regex.and(other: Regex): Regex {
            val first = this
            return Regex("""(?=[\s\S]*(?:${first.pattern}))(?=[\s\S]*(?:${other.pattern}))""", RegexOption.IGNORE_CASE)
        }
    }
}
