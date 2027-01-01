package com.manikant.valo.domain.regions

import com.manikant.valo.core.model.Merchant
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.regions.formats.MessageFormat
import kotlinx.datetime.Month

/**
 * Everything country-specific that ingest and the ledger need, behind one interface (PROJECT §4,
 * "Region-neutral core and regional packs"). The core asks the active packs ([ActiveRegions]);
 * a pack never reaches into the core's internals. Packs are pure Kotlin data and rules, bundled
 * with the app and versioned; `:app` hands them to the [RegionPackRegistry].
 */
interface RegionPack {
    /** Stable id, stored in settings: `"in"`. Never renamed. */
    val id: String

    /** ISO 3166-1 alpha-2 codes of the countries the pack covers, upper case (`"IN"`). */
    val countries: Set<String>

    val defaults: RegionDefaults

    /** How the region's SMS senders identify themselves. */
    val senders: SenderScheme

    /** Message templates, read without a model. */
    val formats: List<MessageFormat>

    val classifier: ClassifierRules

    val rails: RailRules

    /** Bank and issuer names for instrument labels, by sender code (`"HDFCBK"` → `"HDFC"`). */
    val banks: Map<String, String>

    val merchants: MerchantRules

    val statements: StatementRules

    val safety: ScamHelp

    /** Package names of the region's bank and payment apps whose notifications may be read. */
    val notificationApps: Set<String>

    /** Chat examples in the region's languages, added to the assistant's few-shot bank while the pack is on. */
    val chatExamples: List<ChatExample> get() = emptyList()

    /** The region's words for kinds of spending, and its merchants for them, added to the core's terms. */
    val chatTerms: List<ChatTerm> get() = emptyList()

    /**
     * Phrases in the region's languages that ask Valo to remember something, at the start or the
     * end of a message ("yaad rakhna"), added to the core's English ones.
     */
    val noteCues: List<String> get() = emptyList()

    /** Phrases in the region's languages that ask for advice Valo doesn't give, declined before the model. */
    val adviceQuestions: List<AdviceQuestion> get() = emptyList()

    /**
     * Phrases in the region's languages that make a question about a scam on their own ("OTP
     * manga", "galti se paise"): the chat answers them with the fixed scam help, before the model.
     */
    val scamQuestions: List<String> get() = emptyList()
}

/** A pack's defaults: the core never assumes any of these. */
data class RegionDefaults(
    /** ISO 4217 code of the region's currency (`"INR"`). Only the code: money types stay in the core. */
    val currencyCode: String,
    /** The order of day and month in the dates the region's messages print. */
    val dateOrder: DateOrder,
    /** BCP 47 language tags of the messages and examples the pack knows, most common first. */
    val languages: List<String>,
    /**
     * The month the region's financial year starts in, for "this financial year" in the chat
     * (April in India, July in Australia). January, the calendar year, unless the pack says otherwise.
     */
    val financialYearStart: Month = Month.JANUARY,
)

enum class DateOrder { DAY_MONTH_YEAR, MONTH_DAY_YEAR, YEAR_MONTH_DAY }

/**
 * A region's SMS sender-ID scheme. India's DLT headers (`VM-HDFCBK-S`: operator and circle, the
 * entity's code, a message-type suffix) are one; others are plain alphanumeric IDs or short codes.
 *
 * The scheme is also the first half of sender verification: a built-in SMS format's reading
 * counts on its own only when the sender is one the scheme reads and [sendsAlerts] allows, and,
 * for a format that names its institution's codes, one [sentBy] that institution. A reading from
 * any other sender waits for the user (spoofed alphanumeric senders are possible in many countries).
 */
fun interface SenderScheme {
    /** The entity code [sender] carries under this scheme (`"HDFCBK"`), or `null` when it isn't one of its senders. */
    fun code(sender: String): String?

    /**
     * Whether the region's rules let [sender] send account alerts at all: a sender the scheme
     * reads that isn't registered for marketing only (India's promotional `-P` headers).
     * By default, every sender the scheme reads.
     */
    fun sendsAlerts(sender: String): Boolean = code(sender) != null

    /**
     * Whether [code], an entity code this scheme read, belongs to the institution a format names
     * by [institutionCodes] ([com.manikant.valo.domain.regions.formats.MessageFormat.senders]).
     * By default, it must be one of them. A scheme under which one institution sends from a family
     * of codes (one for card alerts, another for UPI) widens this to the family.
     */
    fun sentBy(code: String, institutionCodes: Set<String>): Boolean = code in institutionCodes
}

/** Which ordered noise stage of the classifier a rule belongs to; each stage gives a message class. */
enum class RuleStage { SCAM, OTP, COLLECT, MANDATE, STATEMENT, NOTICE }

/** A named classifier rule a pack adds to one [RuleStage]. Pack rules run before the generic ones of the stage. */
class ClassifierRule(val name: String, val stage: RuleStage, val pattern: Regex)

/** What a pack adds to the message classifier. */
class ClassifierRules(
    /** An amount with the region's currency marker (`Rs.500`, `₹ 500`, `500 INR`). */
    val amount: Regex? = null,
    /**
     * Matches at the end of the few characters glued in front of a number when they are a
     * currency marker (`Rs500`), so the number still counts as an amount.
     */
    val gluedAmountMarker: Regex? = null,
    /** Past-tense money verbs in the region's languages, beyond the generic English ones. */
    val moneyVerbs: Regex? = null,
    /** Words that say a payment was reversed, beyond the generic ones (a rail's reversal code). */
    val reversalWords: Regex? = null,
    val rules: List<ClassifierRule> = emptyList(),
)

/** A region's payment rails and what their names tell the ledger. */
class RailRules(
    /** Rail names, for labels and model hints: UPI, IMPS, NEFT… */
    val names: List<String> = emptyList(),
    /** The kind a printed rail or mode label gives away (`ATM`, `CHRG`, a rail's reversal code). */
    val modeKinds: Map<String, TxnKind> = emptyMap(),
    /** Tokens a payment handle's local part carries for the rail without naming the payee (`upi`). */
    val handleNoise: Set<String> = emptySet(),
    /** Reference-number words the region's messages print before a reference (`utr`). */
    val referenceWords: Regex? = null,
    /** A rail's stored-value balance on the phone (UPI Lite), if the region has one. */
    val storedValue: StoredValueRail? = null,
    /** Apps people pay card bills through, whose payments are bill payments only when a card credit follows. */
    val billPayApps: BillPayApps? = null,
)

/** A stored-value balance tied to a rail: topped up from an account, spent without per-payment alerts. */
class StoredValueRail(
    /** Its name in labels: "UPI Lite". */
    val label: String,
    /** Provider key when a message names the balance but not the app that holds it. */
    val unnamedProvider: String,
    /** A payee that is the balance itself ("UPI Lite"); matched against the whole payee. */
    val payeeName: Regex,
    /** The balance named in a message's text, for the instrument it describes. */
    val textCue: Regex,
    /** Payment-handle local parts that load it (`upilite@…`). */
    val handlePrefixes: List<String>,
)

/** Apps people pay card bills through: a whole payee name, or a handle whose first token is one of [handleTokens]. */
class BillPayApps(val payeeName: Regex, val handleTokens: Set<String>)

/** What a pack adds to merchant naming. */
class MerchantRules(
    /** The seed dictionary: common merchants and billers with their category. */
    val seeds: List<Merchant> = emptyList(),
    /** Words that mark a business rather than a person in the region's payee names. */
    val businessWords: Set<String> = emptySet(),
    /** The region's payment gateways, never the merchant wherever printed (`razorpay`). */
    val gateways: Set<String> = emptySet(),
    /** Gateway codes and payment apps that only mark a channel before `*` or at a handle's start. */
    val channelPrefixes: Set<String> = emptySet(),
    /**
     * Titles the region's banks print before a person's name, lower case, beyond the core's English
     * ones ("mr", "dr"): a transfer to "SHRI ARJUN MEHTA" is to Arjun Mehta.
     */
    val personTitles: Set<String> = emptySet(),
    /**
     * Payees that take money into investments in the region: fund houses and their registrars,
     * exchanges' fund platforms and clearing, brokers, state savings schemes (#294). Matched in
     * a payee's name or a UPI ID's words, beyond the core's English words ("mutual fund").
     */
    val investmentPayees: Regex? = null,
)

/** How the region's bank statements describe a line. */
class StatementRules(
    /**
     * A rail narration with three groups: a reversal prefix (non-empty means a reversal), the
     * counterparty's name, and a tail (a payment handle, or `FAILED`).
     */
    val railNarrations: List<Regex> = emptyList(),
    /** Narrations whose first group is the counterparty's name: a rail or mandate prefix around it. */
    val namedNarrations: List<Regex> = emptyList(),
)

/**
 * The fixed scam-warning text (PROJECT §9): a string-resource key the app resolves in the user's
 * language, plus the region's helpline and reporting site.
 */
data class ScamHelp(val textKey: String, val helpline: String?, val reportSite: String?) {
    companion object {
        /** No pack: never share an OTP; call the number on your card; report to the police or consumer authority. */
        val GENERIC = ScamHelp(textKey = "scam_help_generic", helpline = null, reportSite = null)
    }
}

/**
 * A verified example for the assistant's few-shot bank in the region's languages: a question and
 * the reply it should get, a tool call as JSON (`{"tool": …, "args": {…}}`) or `{"answer": "…"}`.
 * The assistant picks the closest few for each question (PROJECT §8 job 2).
 */
data class ChatExample(
    val question: String,
    val reply: String,
    /** BCP 47 tag, or a pack's own label for a mixed language (`"hi-Latn"` for Hinglish). */
    val language: String,
)

/**
 * Phrases that on their own ask for advice of one [topic] (PROJECT §9 scope rules): `investment`,
 * `tax`, `insurance`, `loan` or `product`. They are matched as whole words, anywhere in a message.
 */
data class AdviceQuestion(val topic: String, val phrases: List<String>) {
    init {
        require(topic in TOPICS) { "unknown advice topic $topic" }
    }

    companion object {
        val TOPICS = setOf("investment", "tax", "insurance", "loan", "product")
    }
}

/**
 * A pack's words for a kind of spending (PROJECT §7, fuzzy term → exact filter). [concept] joins
 * the core's term of that id ("car", "food") or starts a new one; the pack's [phrases],
 * [categories] and [merchants] are added to it. Merchants are names as a `merchants` filter
 * matches them (the merchant's id or a printed payee's start).
 */
data class ChatTerm(
    val concept: String,
    val phrases: List<String>,
    /** v1 category ids. */
    val categories: List<String> = emptyList(),
    val merchants: List<String> = emptyList(),
)
