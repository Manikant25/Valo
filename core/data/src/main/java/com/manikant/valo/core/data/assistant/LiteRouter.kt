package com.manikant.valo.core.data.assistant

/**
 * Valo Lite's strict English router (#243 QA-23). Every word must be one it knows ([KNOWN]);
 * "food", "week", "compared" or "it" mean the question needs the model. "on", "for" and "at" may
 * stand alone, but whatever follows them must be known too, so "spent on food" is never answered as
 * all spending. No region-specific word is needed here, so none is in it.
 */
internal object LiteRouter {

    fun route(question: String): LiteAnswers.Ask? {
        val words = WORD.findAll(question.lowercase().replace('’', '\'')).map { it.value }.toSet()
        val known = words.isNotEmpty() && words.all { it in KNOWN }
        val kind = if (known) kindOf(words) else null
        return kind?.takeIf { periodFits(it, words) }?.let { LiteAnswers.Ask(it, monthOf(words)) }
    }

    private fun kindOf(words: Set<String>): LiteAnswers.Kind? = when {
        words.hasAny(SAFE_WORDS) || words.asks("can", SPEND_WORDS) -> LiteAnswers.Kind.SAFE
        words.hasAny(DUE_WORDS) -> LiteAnswers.Kind.DUES
        words.hasAny(CATEGORY_WORDS) || words.asks("where", GO_WORDS) -> LiteAnswers.Kind.TOP_CATEGORIES
        words.hasAny(PAYEE_WORDS) || words.asks("who", PAID_WORDS) -> LiteAnswers.Kind.TOP_PAYEES
        words.hasAny(SPEND_WORDS) -> LiteAnswers.Kind.SPENT
        else -> null
    }

    /**
     * "last" and "this" only ever qualify the month, and the day words ("today", "until payday")
     * belong to safe to spend alone, which is never about a month.
     */
    private fun periodFits(kind: LiteAnswers.Kind, words: Set<String>): Boolean {
        val month = "month" in words
        val qualifierAlone = words.hasAny(MONTH_QUALIFIERS) && !month
        val dayFits = if (kind == LiteAnswers.Kind.SAFE) !month else !words.hasAny(SAFE_ONLY)
        return !qualifierAlone && dayFits
    }

    private fun monthOf(words: Set<String>): String = if (words.hasAny(LAST_WORDS)) MONTH_LAST else MONTH_THIS

    private fun Set<String>.hasAny(of: Set<String>) = any { it in of }

    private fun Set<String>.asks(word: String, of: Set<String>) = word in this && hasAny(of)

    private const val MONTH_THIS = "this_month"
    private const val MONTH_LAST = "last_month"

    private val WORD = Regex("""[a-z']+""")

    private val SPEND_WORDS = setOf("spend", "spent", "spending", "expenses", "expense", "spends")
    private val CATEGORY_WORDS = setOf("category", "categories")
    private val PAYEE_WORDS = setOf("payee", "payees", "merchant", "merchants", "shops", "places")
    private val PAID_WORDS = setOf("paid", "pay")
    private val GO_WORDS = setOf("go", "went", "goes")
    private val DUE_WORDS = setOf("due", "dues", "bills", "upcoming")
    private val SAFE_WORDS = setOf("safe", "safely")
    private val SAFE_ONLY = setOf("today", "day", "per", "until", "payday")
    private val LAST_WORDS = setOf("last", "previous")
    private val MONTH_QUALIFIERS = LAST_WORDS + "this"

    /** Every word Lite understands; any other word means the question needs the model. */
    private val KNOWN: Set<String> = SPEND_WORDS + CATEGORY_WORDS + PAYEE_WORDS + PAID_WORDS + GO_WORDS +
        DUE_WORDS + SAFE_WORDS + SAFE_ONLY + MONTH_QUALIFIERS + setOf(
            "how", "much", "what", "what's", "whats", "did", "do", "does", "have", "has", "i", "i've", "ive",
            "is", "are", "was", "were", "my", "me", "the", "a", "month", "so", "far", "total", "top", "biggest",
            "most", "largest", "main", "by", "where", "money", "who", "to", "can", "show", "tell", "list", "give",
            "please", "in", "all", "coming", "up", "am", "s", "any", "on", "at", "of", "for", "and",
        )
}
