package com.manikant.valo.packs.india

import com.manikant.valo.core.model.Merchant
import com.manikant.valo.domain.regions.AdviceQuestion
import com.manikant.valo.domain.regions.BillPayApps
import com.manikant.valo.domain.regions.ChatExample
import com.manikant.valo.domain.regions.ChatTerm
import com.manikant.valo.domain.regions.ClassifierRule
import com.manikant.valo.domain.regions.ClassifierRules
import com.manikant.valo.domain.regions.DateOrder
import com.manikant.valo.domain.regions.MerchantRules
import com.manikant.valo.domain.regions.RailRules
import com.manikant.valo.domain.regions.RegionDefaults
import com.manikant.valo.domain.regions.RegionPack
import com.manikant.valo.domain.regions.RuleStage
import com.manikant.valo.domain.regions.ScamHelp
import com.manikant.valo.domain.regions.SenderScheme
import com.manikant.valo.domain.regions.StatementRules
import com.manikant.valo.domain.regions.StoredValueRail
import com.manikant.valo.domain.regions.formats.MessageFormat
import kotlinx.datetime.Month

/**
 * India (PLAN SG3): DLT sender headers, the UPI / UPI Lite / IMPS / NEFT / RTGS / NACH rails, the
 * HDFC and Axis formats seen on a real phone and the synthetic catalogue formats, bank names,
 * the merchant and biller seeds, statement narrations, the 1930 / cybercrime.gov.in scam help,
 * the bank and UPI app allow-list, INR and day-first dates.
 */
object IndiaPack : RegionPack {

    override val id = "in"

    override val countries = setOf("IN")

    override val defaults = RegionDefaults(
        currencyCode = "INR",
        dateOrder = DateOrder.DAY_MONTH_YEAR,
        languages = listOf("en-IN", "hi-IN"),
        // April to March.
        financialYearStart = Month.APRIL,
    )

    override val senders = DltSenders

    override val formats: List<MessageFormat> get() = IndiaFormats.ALL

    override val classifier = ClassifierRules(
        amount = Regex("""(?:rs\.?|inr|₹|रु\.?)\s?\d|\d\s?(?:rs|inr)(?![a-z])""", RegexOption.IGNORE_CASE),
        gluedAmountMarker = Regex("""(?:rs|inr|rs\.)$""", RegexOption.IGNORE_CASE),
        // Banks' short forms too: Bank of Baroda's "Dr. from A/C … and Cr. to …",
        // HDFC's "Auto Pay (ACH Mandate) Success".
        moneyVerbs = words(
            """भेजे|भेजा|डेबिट|क्रेडिट|जमा|प्राप्त|dr\.\s+from|auto\s+pay\s+\(ach\s+mandate\)\s+success""",
        ),
        reversalWords = words("""upi-rev"""),
        rules = listOf(
            ClassifierRule(
                "scam-kyc",
                RuleStage.SCAM,
                allOf(
                    words("""pan(?:\s+card)?|aadhaa?r"""),
                    words("""block\w*|suspend\w*|deactivat\w*|update|expire\w*"""),
                ),
            ),
            // The generic scam rules in Hinglish: money sent "by mistake" to return, a power cut
            // tonight, paid tasks from home, an account or KYC about to be shut.
            ClassifierRule(
                "scam-wrong-credit",
                RuleStage.SCAM,
                allOf(words("""galti\s+se"""), words("""wapas|vapas|lauta\w*|return""")),
            ),
            ClassifierRule(
                "scam-disconnection",
                RuleStage.SCAM,
                allOf(
                    words("""bijli|connection"""),
                    words("""kat\s+(?:jayega|jaega|jayegi|denge)|band\s+ho\s+jayega"""),
                ),
            ),
            ClassifierRule(
                "scam-task-job",
                RuleStage.SCAM,
                words("""ghar\s+baithe|roz\s+(?:rs\.?\s?|₹\s?)?[\d,]+\s+kama\w*"""),
            ),
            ClassifierRule(
                "scam-kyc",
                RuleStage.SCAM,
                allOf(words("""kyc|account|khata"""), words("""band\s+ho\s+jayega|block\s+ho\s+jayega""")),
            ),
            ClassifierRule(
                "COLLECT",
                RuleStage.COLLECT,
                Regex("""requested\s+(?:rs|inr|₹)""", RegexOption.IGNORE_CASE),
            ),
            // A bank's "alerts sent in error, please disregard": the money never moved.
            ClassifierRule(
                "BANK_CORRECTION",
                RuleStage.NOTICE,
                words("""(?:re-?sent|sent|triggered)\s+in\s+error|(?:please|kindly|pls)\s+disregard"""),
            ),
            // A mutual fund's SIP receipt: the bank's debit is the transaction.
            ClassifierRule(
                "INVESTMENT_NOTICE",
                RuleStage.NOTICE,
                words(
                    """folio|dear\s+investor|units?\s+(?:allot+ed|allocated)|allot+ed\s+[\d.,]+\s+units|""" +
                        """nav\s+(?:of\s+)?(?:rs\.?\s?|inr\s?|₹\s?)?\d[\d.,]*""",
                ),
            ),
            // A pollution-under-control certificate notice names a fee it didn't charge.
            ClassifierRule(
                "GOVERNMENT_NOTICE",
                RuleStage.NOTICE,
                words("""pollution\s+under\s+control|puc\s+(?:certificate|cert\.?)"""),
            ),
        ),
    )

    override val rails = RailRules(
        names = listOf("UPI", "UPI Lite", "IMPS", "NEFT", "RTGS", "NACH"),
        modeKinds = IndiaFormats.MODE_KINDS,
        handleNoise = setOf("upi"),
        referenceWords = Regex("""rrn|utr""", RegexOption.IGNORE_CASE),
        storedValue = StoredValueRail(
            label = "UPI Lite",
            unnamedProvider = "upi",
            payeeName = cue("""upi\s*lite"""),
            // Letters only around it: "UPI Lite2" still names the balance in an alert's text.
            textCue = Regex("""(?<![a-z])(?:upi\s+lite)(?![a-z])""", RegexOption.IGNORE_CASE),
            handlePrefixes = listOf("upilite"),
        ),
        billPayApps = BillPayApps(payeeName = cue("""cred(?:\s*club)?"""), handleTokens = setOf("cred")),
    )

    override val banks: Map<String, String> = IndiaBanks.BY_SENDER

    override val merchants: MerchantRules by lazy {
        MerchantRules(
            seeds = IndiaMerchants.entries.map {
                Merchant(it.id, it.displayName, it.aliases, it.categoryId, it.billKind)
            },
            businessWords = setOf("kirana", "dhaba", "tapri", "chai", "mandi", "tiffin", "fastag", "bazaar", "bazar"),
            gateways = setOf(
                "razorpay", "rzp", "ccavenue", "billdesk", "cashfree", "bharatpe", "mswipe", "pinelabs", "ezetap",
                "juspay", "instamojo",
            ),
            channelPrefixes = setOf("cca", "bd", "cf", "paytm", "paytmqr", "phonepe"),
            personTitles = setOf("shri", "shree", "sri", "smt", "kumari", "kum", "sh"),
            // Fund houses print "… MF"; registrars, exchange platforms and clearing; brokers; savings schemes.
            investmentPayees = cue(
                """mf|iccl|indian\s+clearing\s+corp\w*|indian\s+cle(?![a-z])|bse\s*star\s*mf|bsestarmf|""" +
                    """nse\s*clearing|nsccl|""" +
                    """cams|camsonline|kfin\w*|karvy|(?:zerodha|groww|upstox|kuvera)\w*|paytm\s*money|""" +
                    """angel\s*(?:one|broking)|demat|nps|nps\s*trust|ppf|sukanya\s*samriddhi|sgb""",
            ),
        )
    }

    override val statements = StatementRules(
        // `UPI/<ref>/<name>/<upi id or FAILED>`, `UPI-AUTOPAY/…`, `IMPS/<ref>/<name>`, `REV-UPI/<ref>/<name>`.
        railNarrations = listOf(
            Regex("""^(REV-)?(?:UPI-AUTOPAY|UPI|IMPS|NETBANKING|NEFT|RTGS)/[^/]*/([^/]+)(?:/([^/]+))?$"""),
        ),
        namedNarrations = listOf(
            Regex("""^(?:NEFT|RTGS)\s+(?:CR|DR)-[A-Z0-9]+-(.+)$"""),
            Regex("""^(?:NACH\s+(?:DR|CR)|UPI)\s+(.+)$"""),
        ),
    )

    override val safety = ScamHelp(textKey = "scam_help_in", helpline = "1930", reportSite = "cybercrime.gov.in")

    override val notificationApps: Set<String> = IndiaApps.PACKAGES

    override val chatExamples: List<ChatExample> get() = IndiaChatExamples.ALL

    override val chatTerms: List<ChatTerm> get() = IndiaChatTerms.ALL

    // Hinglish and Hindi put the verb last: "Ramesh ko 8000 rent hai, yaad rakhna".
    override val noteCues: List<String> = listOf(
        "yaad rakhna ki",
        "yaad rakho ki",
        "yaad rakhna",
        "yaad rakho",
        "yaad rakh lo",
        "yaad rakhiye",
        "note kar lo",
        "note karo",
        "याद रखना कि",
        "याद रखो कि",
        "याद रखना",
        "याद रखो",
        "याद रखिए",
    )

    override val adviceQuestions: List<AdviceQuestion> = listOf(
        AdviceQuestion(
            "investment",
            listOf(
                "kahan invest karu", "kahan invest karun", "kaha invest karu", "invest karna chahiye",
                "invest karu kya", "kaunsa fund", "kaun sa fund", "kaunsa stock", "kaun sa stock", "paisa kahan lagau",
                "sip shuru karu", "invest karun", "kitna invest", "kaunsa mutual fund", "kaun sa mutual fund",
                "mutual fund achha", "mutual fund accha", "fund achha hai", "kahan invest",
                "कहाँ निवेश", "निवेश करूँ", "कौन सा फंड", "कौनसा फंड",
            ),
        ),
        AdviceQuestion(
            "tax",
            listOf(
                "tax kaise bachaye",
                "tax kaise bachau",
                "tax kaise bachaun",
                "tax kaise bachayein",
                "tax bachane",
                "टैक्स कैसे बचाएं",
            ),
        ),
        AdviceQuestion(
            "insurance",
            listOf(
                "kaunsi policy", "kaun si policy", "policy lu", "policy le lu", "insurance lu", "insurance le lu",
                "insurance lena chahiye", "policy leni chahiye", "policy lena chahiye", "kaunsi health policy",
                "term plan lena", "term plan lu", "term plan le lu", "पॉलिसी लूँ", "बीमा लूँ",
            ),
        ),
        AdviceQuestion(
            "loan",
            listOf(
                "loan lu", "loan le lu", "loan le loon", "loan le lun", "loan lena chahiye", "loan lena sahi",
                "loan lekar",
                "लोन लूँ", "लोन लेना चाहिए",
            ),
        ),
        AdviceQuestion(
            "product",
            listOf(
                "kaunsa card lu",
                "kaun sa card lu",
                "kaunsa card lena chahiye",
                "kaunsa credit card",
                "kaun sa credit card",
                "card lena chahiye",
            ),
        ),
    )

    override val scamQuestions: List<String> = listOf(
        "otp manga", "otp maang", "otp maange", "otp mang", "otp de du", "otp de doon", "otp bata du", "otp bata doon",
        "pin bata du", "pin bata doon", "pin de du", "cvv bata du", "cvv de du", "galti se paise", "galti se paisa",
        "kyc band", "lottery jeeti", "lottery lagi",
    )

    private fun words(pattern: String) = Regex("""(?<![\p{L}\d])(?:$pattern)(?![\p{L}\d])""", RegexOption.IGNORE_CASE)

    private fun cue(pattern: String) = Regex("""(?<![a-z0-9])(?:$pattern)(?![a-z0-9])""", RegexOption.IGNORE_CASE)

    /** Both patterns, anywhere in the text; anchored at the start, so a search checks them once. */
    private fun allOf(first: Regex, second: Regex) =
        Regex("""\A(?=[\s\S]*(?:${first.pattern}))(?=[\s\S]*(?:${second.pattern}))""", RegexOption.IGNORE_CASE)
}

/**
 * India's DLT sender headers: `VM-HDFCBK-S` is operator and circle, the entity's code, a
 * message-type suffix. The suffixes TRAI publishes are `-P` promotional, `-S` service, `-T`
 * transactional and `-G` government; older headers carry none. A bank's account alerts are
 * service or transactional messages, so a promotional header never sends one.
 *
 * Real headers are not always upper case: some entities registered a mixed-case code
 * (`AD-ZenBnk`), and phones show it as sent. The code is read whatever its case and given back in
 * upper case, so one entity has one code.
 *
 * A bank registers several headers for one brand (alerts, cards, UPI), and DLT ties each header
 * to its brand, so they keep the brand's first letters and vary the tail (`ZENBNK`, `ZENBUP`). A
 * bank's format therefore accepts any code with the brand letters of one it names ([sentBy]).
 * That widens nothing for a spoofer: a sender outside DLT can put any letters in a header.
 */
object DltSenders : SenderScheme {

    private val HEADER = Regex("""^[A-Z]{2}-([A-Z0-9]{3,9})(?:-([A-Z]))?$""", RegexOption.IGNORE_CASE)

    private const val PROMOTIONAL = "P"

    /** The leading letters of a code that name its brand. */
    private const val BRAND_LETTERS = 4

    override fun code(sender: String): String? = header(sender)?.groupValues?.get(1)?.uppercase()

    override fun sendsAlerts(sender: String): Boolean {
        val header = header(sender) ?: return false
        return !header.groupValues[2].equals(PROMOTIONAL, ignoreCase = true)
    }

    override fun sentBy(code: String, institutionCodes: Set<String>): Boolean =
        institutionCodes.any { known -> code == known || code.startsWith(known.take(BRAND_LETTERS)) }

    private fun header(sender: String) = HEADER.matchEntire(sender.trim())
}
