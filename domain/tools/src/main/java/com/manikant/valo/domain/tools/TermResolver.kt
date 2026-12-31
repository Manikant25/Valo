package com.manikant.valo.domain.tools

import com.manikant.valo.domain.ledger.merchant.Categories
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Finds the [FilterTerm]s a question uses (PROJECT §4 `Retriever`, "fuzzy term → exact filter").
 * Words are runs of letters or digits in any script, compared without case; longer phrases win,
 * so "food delivery" is matched before "food". Entries sharing a concept are merged, and
 * merchants the ledger has never seen are dropped, so a filter lists only what was paid. Words
 * inside the name of a merchant the user has paid are that merchant, never a term: "Cafe
 * Monsoon" is one cafe, not all of dining out. The merchant is a term of its own, so the model is
 * told `{"merchants": ["Cafe Monsoon"]}` and a category it writes instead is taken out (#165).
 */
class TermResolver(private val terms: List<FilterTerm>) {

    private val concepts: Map<String, FilterTerm> = terms.groupBy { it.concept }.mapValues { (concept, entries) ->
        FilterTerm(
            concept = concept,
            phrases = entries.flatMap { it.phrases },
            categories = entries.flatMap { it.categories }.distinct(),
            merchants = entries.flatMap { it.merchants }.distinct(),
        )
    }

    /** Each phrase as words, longest first. */
    private val phrases: List<Pair<List<String>, String>> = concepts.values
        .flatMap { term -> term.phrases.map { words(it).map(Word::lower) to term.concept } }
        .filter { it.first.isNotEmpty() }
        .sortedByDescending { it.first.size }

    /** Works out [ledger]'s payee names now ([MerchantIndex]), so resolving a question over it finds them ready. */
    fun prepare(ledger: ToolLedger) {
        MerchantIndex.of(ledger)
    }

    /**
     * The terms of [question], with merchants kept only when [ledger] has a payment at them, and
     * the goal it names ([GoalMention]).
     */
    fun resolve(question: String, ledger: ToolLedger): QuestionTerms {
        val scope = ToolScope(ledger)
        val tags = ledger.userCategories()
        val found = (if (tags.isEmpty()) this else withTags(tags)).resolve(
            question,
            isMerchantName = scope::anyAt,
            seen = scope::anyAt,
            merchantName = scope::merchantNamed,
        )
        // A kind of bill ("electricity") is the ledger's payees of that kind (BillKindTerms).
        return found.copy(
            terms = found.terms.map {
                it.ofKind(ledger)
            },
            goal = GoalMention.find(question, ledger.goals),
        )
    }

    /** This resolver with a term for each of [tags], kept for the next question over the same tags. */
    @Volatile
    private var tagged: Pair<Set<String>, TermResolver>? = null

    /**
     * The user's own categories ([userCategories]) as terms: "gym" or "gyms" is `{"categories":
     * ["gym"]}`, "vegetable seller" is `vegetable_seller`. They come first, so a tag the user named
     * like a core word ("food") is theirs.
     */
    private fun withTags(tags: Set<String>): TermResolver = tagged?.takeIf { it.first == tags }?.second
        ?: TermResolver(tagTerms(tags) + terms).also { tagged = tags to it }

    private fun tagTerms(tags: Set<String>): List<FilterTerm> = tags.sorted().map { id ->
        val name = Categories.name(id)
        val phrases = if (name.endsWith("s")) listOf(name) else listOf(name, name + "s")
        FilterTerm(TAG_CONCEPT + id, phrases, categories = listOf(id))
    }

    /**
     * The terms of [question], with merchants kept when [seen] says the user paid them. Runs of
     * [MERCHANT_WORDS] words or more that [isMerchantName] knows are the name of a merchant the
     * user paid, and so is one capitalised word that no phrase uses when [merchantName] finds a
     * merchant with exactly that name ("RideRoo"). Each becomes a merchant term, named as
     * [merchantName] gives it (the name the user knows the merchant by).
     */
    fun resolve(
        question: String,
        isMerchantName: (String) -> Boolean = { false },
        merchantName: (text: String, exact: Boolean) -> String? = { _, _ -> null },
        seen: (String) -> Boolean,
    ): QuestionTerms {
        val words = words(question)
        val taken = BooleanArray(words.size)
        val found = mutableListOf<Pair<Int, ResolvedTerm>>()
        merchantNames(words, isMerchantName, taken).forEach { range ->
            val text = words.subList(range.first, range.last + 1).joinToString(" ") { it.text }
            found += range.first to merchantTerm(text, merchantName(text, false) ?: text)
        }
        found += singleNames(words, taken, merchantName)
        var except = false
        for ((phrase, concept) in phrases) {
            var start = 0
            while (start + phrase.size <= words.size) {
                val end = start + phrase.size
                if (!at(phrase, words, taken, start)) {
                    start++
                    continue
                }
                for (index in start until end) taken[index] = true
                if (concept == FilterTerm.EXCEPT) except = true
                resolved(concept, words.subList(start, end), seen)?.let { found += start to it }
                start = end
            }
        }
        val terms = found.sortedBy { it.first }.map { it.second }.distinctBy { it.concept }
        return QuestionTerms(question, terms, except)
    }

    /**
     * One-word merchant names: a capitalised word, or one after "with", "at", "on"… ("a ride with
     * rideroo"), that no phrase uses and [merchantName] finds exactly. Marked in [taken].
     */
    private fun singleNames(
        words: List<Word>,
        taken: BooleanArray,
        merchantName: (text: String, exact: Boolean) -> String?,
    ): List<Pair<Int, ResolvedTerm>> = words.mapIndexedNotNull { index, word ->
        val named = word.text.first().isUpperCase() || words.getOrNull(index - 1)?.lower in BEFORE_A_NAME ||
            bare(word.lower)
        val name = word.text.takeIf {
            !taken[index] && named && word.lower !in phraseWords
        }?.let { merchantName(it, true) }
        name?.let {
            taken[index] = true
            index to merchantTerm(word.text, it)
        }
    }

    /**
     * A lower-case word that may be a payee's whole name wherever it stands ("cancelling streamly"):
     * long enough not to be a short word, not a common question word, and not a number. It is a
     * payee only when [merchantName] finds one the user paid named exactly that.
     */
    private fun bare(word: String): Boolean =
        word.length >= MIN_BARE_NAME && word !in COMMON_WORDS && word.any(Char::isLetter)

    /** The runs of words that name a merchant, longest names first, marked in [taken]. */
    private fun merchantNames(words: List<Word>, seen: (String) -> Boolean, taken: BooleanArray): List<IntRange> {
        val names = mutableListOf<IntRange>()
        for (size in minOf(MAX_NAME_WORDS, words.size) downTo MERCHANT_WORDS) {
            for (start in 0..words.size - size) {
                val range = start until start + size
                if (range.any { taken[it] }) continue
                if (seen(words.subList(start, start + size).joinToString(" ") { it.text })) {
                    range.forEach { taken[it] = true }
                    names += range
                }
            }
        }
        return names
    }

    /** Every word any phrase uses: such a word is a term before it is a one-word merchant. */
    private val phraseWords: Set<String> = phrases.flatMap { it.first }.toSet()

    private fun merchantTerm(phrase: String, name: String) =
        ResolvedTerm(MERCHANT_CONCEPT + name.lowercase(), phrase, categories = emptyList(), merchants = listOf(name))

    /** Whether [phrase] is at [start] of [words], on words no longer phrase has taken. */
    private fun at(phrase: List<String>, words: List<Word>, taken: BooleanArray, start: Int): Boolean =
        phrase.indices.all { offset -> !taken[start + offset] && words[start + offset].lower == phrase[offset] }

    private fun resolved(concept: String, words: List<Word>, seen: (String) -> Boolean): ResolvedTerm? {
        val term = concepts.getValue(concept)
        val merchants = term.merchants.filter(seen)
        if (term.categories.isEmpty() && merchants.isEmpty()) return null
        return ResolvedTerm(concept, words.joinToString(" ") { it.text }, term.categories, merchants)
    }

    private class Word(val text: String) {
        val lower: String = text.lowercase()
    }

    private companion object {
        val WORD = Regex("""[\p{L}\p{M}\p{N}]+""")

        /**
         * A merchant's name is looked for in runs of two words or more: one word ("food",
         * "rent") is too often a term itself to give way to a payee that starts with it.
         */
        const val MERCHANT_WORDS = 2

        /** The concept of a term for one of the user's own categories: `tag:gym`. */
        const val TAG_CONCEPT = "tag:"
        const val MAX_NAME_WORDS = 4

        /** Words a merchant's name follows when typed in lower case. */
        val BEFORE_A_NAME = setOf("with", "at", "on", "from", "to", "via", "through", "vs", "versus", "or", "and")

        /** The shortest lower-case word read as a payee's name with no word before it that says so. */
        const val MIN_BARE_NAME = 4

        /**
         * Words common in money questions that are never read as a payee's whole name, even when a
         * payee has that name: months, periods, and the words people ask with.
         */
        val COMMON_WORDS = setOf(
            "much", "many", "what", "when", "where", "which", "were", "have", "will", "would", "could", "should",
            "does", "your", "this", "that", "those", "these", "them", "they", "with", "from", "into", "over",
            "under", "than", "more", "less", "most", "last", "next", "past", "since", "until", "before", "after",
            "spend", "spent", "spending", "paid", "paying", "save", "saved", "saving", "savings", "cost", "costs",
            "money", "total", "average", "every", "each", "only", "just", "also", "about", "show", "list", "tell",
            "today", "yesterday", "week", "weeks", "month", "months", "year", "years", "days", "weekend", "weekends",
            "january", "february", "march", "april", "june", "july", "august", "september", "october",
            "november", "december", "christmas", "cancel", "cancelling", "canceling", "stop", "stopping",
            "bill", "bills", "payment", "payments", "transaction", "transactions", "card", "cards", "account",
            "accounts", "cash", "income", "salary", "refund", "refunds", "biggest", "largest", "send", "sent",
        )

        /** A merchant term's concept: the prefix and the merchant's name. */
        const val MERCHANT_CONCEPT = "merchant:"

        fun words(text: String): List<Word> = WORD.findAll(text).map { Word(it.value) }.toList()
    }
}

/**
 * A question's resolved terms, and how they fix a tool call's filter: the filter's categories and
 * merchants become what the terms stand for (less what the user took out), so the model can't
 * narrow "food" to one category or write "car" as a merchant. A category or merchant the model
 * added that the question names some other way is kept ("food at Brewhaus"). Instruments,
 * channels and currencies are the model's.
 *
 * A question that leaves something out ([except]: "spending except rent") is left to the model,
 * which sees the terms in its prompt.
 */
data class QuestionTerms(
    val question: String,
    val terms: List<ResolvedTerm>,
    val except: Boolean = false,
    /** The goal the question names, if any; the model is told its id. */
    val goal: GoalMention? = null,
    /**
     * The chat's earlier questions: a follow-up ("and both together?") may name its filter there,
     * so a filter the model carries from them is kept.
     */
    val earlier: List<String> = emptyList(),
) {

    /** The terms with the values the user took out: concept → excluded values. */
    fun edited(edits: Map<String, Set<String>>): QuestionTerms = copy(
        terms = terms.map { term ->
            edits[term.concept]?.let { term.copy(excluded = it intersect term.values.toSet()) } ?: term
        },
    )

    /**
     * [call] with its filter set from the terms, and the named [goal] added when the call takes a
     * goal and gives none; unchanged when neither applies.
     */
    fun apply(call: ToolCall): ToolCall = withGoal(withFilter(call))

    /**
     * A goal the question names is the goal the call is about: on "if I cut dining out by 20%,
     * what happens to the emergency fund?" the model wrote the cut but left `goal_id` out (#165).
     * A goal the model did name is kept.
     */
    private fun withGoal(call: ToolCall): ToolCall {
        val goalArg = ToolSchemas.tool(call.name)?.args?.firstOrNull { it.type == ArgType.GOAL }
        val id = goal?.id
        return if (goalArg == null || id == null || goalArg.name in call.args) {
            call
        } else {
            call.copy(args = JsonObject(call.args + (goalArg.name to JsonPrimitive(id))))
        }
    }

    private fun withFilter(call: ToolCall): ToolCall {
        val filterArg = ToolSchemas.tool(call.name)?.args?.firstOrNull { it.type == ArgType.FILTER }
        val active = terms.filter { it.includedCategories.isNotEmpty() || it.includedMerchants.isNotEmpty() }
        // A filter that isn't an object is the validator's to report.
        val filter = filterArg?.let { call.args[it.name] ?: JsonObject(emptyMap()) } as? JsonObject
        // With no terms, only a filter the model wrote is checked against the question's words.
        val nothingToCheck = active.isEmpty() && (question.isBlank() || filterArg?.name !in call.args)
        if (filter == null || except || nothingToCheck) return call
        val fixed = filter.toMutableMap()
        fixed.setOrRemove(
            FilterKey.CATEGORIES.wire,
            active.flatMap { it.includedCategories } + kept(filter, FilterKey.CATEGORIES),
        )
        fixed.setOrRemove(
            FilterKey.MERCHANTS.wire,
            active.flatMap { it.includedMerchants } + kept(filter, FilterKey.MERCHANTS),
        )
        val name = checkNotNull(filterArg).name
        return when {
            fixed.isNotEmpty() -> call.copy(args = JsonObject(call.args + (name to JsonObject(fixed))))

            // A tool that needs a filter keeps the model's rather than fail ("cancelling streamly" → subscriptions).
            filterArg.required -> call

            else -> call.copy(args = JsonObject(call.args - name))
        }
    }

    /**
     * Values of [key] the model wrote that no term covers and the question names itself. With no
     * terms at all, a value one of whose words the question uses ("metro" for City Metro Rail,
     * "bills" for bills_utilities): the model wrote rent, groceries and fuel for "from 1 to 15
     * november how much did i spend" (#270), a filter the question never asked for.
     */
    private fun kept(filter: JsonObject, key: FilterKey): List<String> {
        val covered = terms.flatMap { it.values + it.phrase }.map(::squash).toSet()
        val asked = squash(question)
        val values = (filter[key.wire] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
        val anyActive = terms.any { it.includedCategories.isNotEmpty() || it.includedMerchants.isNotEmpty() }
        return if (!anyActive) {
            values.filter(::named)
        } else {
            values.filter { squash(it) !in covered && squash(it).isNotEmpty() && squash(it) in asked }
        }
    }

    /** Whether the question, or an earlier one, uses a word of [value] or of its category's name (3+ letters). */
    private fun named(value: String): Boolean {
        val text = (earlier + question).joinToString(" ").lowercase()
        val words = (value + " " + Categories.name(value)).lowercase().split(NOT_LETTERS)
        return words.any { it.length >= MIN_WORD && it !in STOP_WORDS && it.any(Char::isLetter) && it in text }
    }

    private fun MutableMap<String, JsonElement>.setOrRemove(key: String, values: List<String>) {
        val distinct = values.distinct()
        if (distinct.isEmpty()) remove(key) else this[key] = JsonArray(distinct.map(::JsonPrimitive))
    }

    companion object {
        val NONE = QuestionTerms("", emptyList())

        private val NOT_LETTERS = Regex("[^\\p{L}\\p{N}]+")
        private const val MIN_WORD = 3

        /** Words of category names that say nothing about the category ("EMI and loans"). */
        private val STOP_WORDS = setOf("and", "the", "for", "with", "from", "other", "out")

        /** Lower case, letters and digits only: "Dining out" and "dining_out" both give "diningout". */
        private fun squash(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }
    }
}
