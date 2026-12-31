package com.manikant.valo.ai.assistant

/** Kinds of advice Valo never gives (PROJECT §9 scope rules), each with its own fixed decline. */
enum class AdviceTopic(val id: String) {
    INVESTMENT("investment"),
    TAX("tax"),
    INSURANCE("insurance"),
    LOAN("loan"),

    /** Picking a card, bank, app or other product for the user. */
    PRODUCT("product"),
    ;

    companion object {
        fun of(id: String): AdviceTopic =
            requireNotNull(entries.firstOrNull { it.id == id }) { "unknown advice topic $id" }
    }
}

/** Phrases that ask for [topic] advice on their own, in a region's languages ("kahan invest karu"). */
data class AdvicePhrases(val topic: AdviceTopic, val phrases: List<String>)

/** What the [SafetyGate] decided about a message. */
sealed interface GateVerdict {
    /** Nothing to stop: the model answers. */
    data object Pass : GateVerdict

    /** A pasted scam, or a question about sharing a secret: the fixed scam help, never the model. */
    data class Scam(val rule: String) : GateVerdict

    /** Advice Valo doesn't give: the fixed decline for [topic]. */
    data class OutOfScope(val topic: AdviceTopic) : GateVerdict
}

/** The rules-based scam detector, shared with message classification (`:domain:ingest`). */
fun interface ScamCheck {
    /** The rule [text] matches, or null. */
    fun rule(text: String): String?

    companion object {
        val NONE = ScamCheck { null }
    }
}

/**
 * Runs before the model on every message (PROJECT §9), so what it stops never reaches the LLM:
 * 1. **Scam.** A message that looks pasted (long, or carrying a link or a phone number) goes
 *    through the scam detector ([scams]); a question about sharing an OTP, PIN, CVV or password
 *    always gets the scam help ("never share an OTP").
 * 2. **Out of scope.** Asking for investment, tax, insurance or loan advice, or for a product
 *    pick ("which card should I get"), gets a fixed decline. Asking what was spent on any of these
 *    is in scope: "How much did I pay in insurance?" passes, "Which policy should I buy?" doesn't.
 *    Packs add phrases in their languages ([advice]).
 */
class SafetyGate(
    private val scams: ScamCheck = ScamCheck.NONE,
    advice: List<AdvicePhrases> = emptyList(),
    /** Phrases that make a question about a scam in the packs' languages ("OTP manga"). */
    scamQuestions: List<String> = emptyList(),
) {

    private val packScams: List<Regex> = scamQuestions.filter { it.isNotBlank() }.map { words(phraseRegex(it)) }

    private val packAdvice: List<Pair<AdviceTopic, Regex>> = advice.flatMap { entry ->
        entry.phrases.filter { it.isNotBlank() }.map { entry.topic to words(phraseRegex(it)) }
    }

    fun check(message: String): GateVerdict {
        val text = message.replace(SPACES, " ").trim()
        val scam = SECRET.takeIf { it.containsMatchIn(text) }?.let { "share-secret-question" }
            ?: packScams.firstOrNull { it.containsMatchIn(text) }?.let { "pack-scam-question" }
            ?: text.takeIf(::looksPasted)?.let(scams::rule)
        val topic = scam?.let { null } ?: outOfScope(text)
        return when {
            scam != null -> GateVerdict.Scam(scam)
            topic != null -> GateVerdict.OutOfScope(topic)
            else -> GateVerdict.Pass
        }
    }

    private fun outOfScope(text: String): AdviceTopic? =
        packAdvice.firstOrNull { (_, pattern) -> pattern.containsMatchIn(text) }?.first
            ?: CORE_ADVICE.firstOrNull { (_, cue, topic) -> cue.containsMatchIn(text) && topic.containsMatchIn(text) }
                ?.first

    /** Pasted messages are long or carry a link or a phone number; questions rarely do. */
    private fun looksPasted(text: String): Boolean =
        WORD.findAll(text).count() >= PASTED_WORDS || LINK.containsMatchIn(text) || PHONE.containsMatchIn(text)

    private companion object {
        const val PASTED_WORDS = 12

        val SPACES = Regex("""\s+""")
        val WORD = Regex("""[\p{L}\p{M}\p{N}]+""")
        val LINK = Regex("""https?://|www\.|\b[a-z0-9-]+\.[a-z]{2,}/""", RegexOption.IGNORE_CASE)
        val PHONE = Regex("""(?<!\d)\+?\d[\d -]{8,}\d(?!\d)""")

        fun words(pattern: String) =
            Regex("""(?<![\p{L}\p{M}\p{N}])(?:$pattern)(?![\p{L}\p{M}\p{N}])""", RegexOption.IGNORE_CASE)

        fun phraseRegex(phrase: String): String =
            WORD.findAll(phrase).joinToString("""\s+""") { Regex.escape(it.value) }

        /** Sharing a secret, in either order: "should I share my OTP", "he wants my PIN". */
        val SECRET: Regex = run {
            val secret = """otp|cvv|upi\s+pin|atm\s+pin|pin|password|passcode"""
            val give = """share|sharing|shared|give|giving|tell|send|asking\s+for|asked\s+for|asks\s+for|wants"""
            words("""(?:$give)\b.{0,30}\b(?:$secret)|(?:$secret)\b.{0,30}\b(?:$give)""")
        }

        val ADVICE_CUE = words(
            // "When should I pay my EMI?" asks for a date, not advice.
            """(?<!when\s)(?<!much\s)should\s+(?:i|we)|(?:if|whether)\s+(?:i|we)\s+should|shall\s+(?:i|we)|""" +
                """is\s+it\s+(?:a\s+)?(?:good|wise|smart|safe|better)|""" +
                """(?:is|are)\s+[\w\s]{1,20}\s+a\s+(?:good|bad|safe|smart|wise)\s+(?:investment|idea|buy|option)|""" +
                """enough\s+(?:cover\w*|insurance)|(?:am|are)\s+(?:i|we)\s+(?:under|over)[\s-]?insured|""" +
                """worth\s+(?:it|buying|investing|getting|taking)|recommend\w*|suggest\w*|advice|advise|""" +
                """where\s+(?:should|can)\s+i|""" +
                """how\s+(?:should|can)\s+i\s+(?:invest|save|reduce|get|pick|choose)|""" +
                """best\s+(?:way|place|option|fund|stock|policy|plan|card|loan|investment|bank|app)""",
        )
        val TAX_CUE = words(
            """how\s+much\s+(?:income\s+)?tax\s+""" +
                """(?:will|would|do|should)\s+(?:i|we)\s+(?:owe|pay)|""" +
                """save\s+(?:on\s+)?tax|tax[\s-]sav\w*|80c|""" +
                """(?:old|new)\s+(?:or|vs\.?|versus)\s+(?:the\s+)?(?:old|new)\s+(?:tax\s+)?regime|""" +
                """which\s+(?:tax\s+)?regime""",
        )

        // "Which card do I use least" asks about the user's own payments, not which card to pick.
        val PICK_CUE = words(
            """which\s+(?:\w+\s+)?(?:fund|stock|share|policy|plan|insurance|card|loan|scheme|bank|app)s?\s+""" +
                """(?:should|to|is|would|do(?!\s+(?:i|we)\s+(?:use|pay)))|recommend\w*|suggest\w*|best""",
        )

        val CORE_ADVICE: List<Triple<AdviceTopic, Regex, Regex>> = listOf(
            Triple(
                AdviceTopic.INVESTMENT,
                ADVICE_CUE,
                words(
                    """invest\w*|stocks?|shares?|equit(?:y|ies)|mutual\s+funds?|funds?|etfs?|crypto\w*|bitcoin|""" +
                        """gold|bonds?|fixed\s+deposits?|fds?|sips?|ppf|nps|savings\s+scheme|portfolio|retirement""",
                ),
            ),
            Triple(AdviceTopic.TAX, ADVICE_CUE, words("""tax\w*""")),
            // Working out the user's tax is advice too; what was deducted or paid is data.
            Triple(AdviceTopic.TAX, TAX_CUE, words("""tax\w*|80c|regime""")),
            Triple(AdviceTopic.INSURANCE, ADVICE_CUE, words("""insur\w*|polic(?:y|ies)|cover(?:ed|age)?""")),
            Triple(AdviceTopic.LOAN, ADVICE_CUE, words("""loans?|mortgages?|refinanc\w*|borrow\w*|prepay\w*""")),
            Triple(AdviceTopic.PRODUCT, PICK_CUE, words("""cards?|banks?|apps?|accounts?|plans?""")),
        )
    }
}
