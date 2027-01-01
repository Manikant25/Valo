package com.manikant.valo.domain.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What a question asks for besides its period and terms (#270): a metric (an average per week,
 * the biggest five, how many, the median, a share), money in or savings, a kind of transaction
 * (cash withdrawn, refunds, failed payments, moves between own accounts, investments), what to leave out,
 * amounts over or under a figure, weekends, a month-by-month view, or "more than usual". Found
 * by [QuestionIntentParser] from the words, in English and without a model.
 *
 * [apply] turns a spend call the model picked into the `query_money` call the question needs, so
 * "average spend per week" never comes back as a total and "excluding rent" never as rent only.
 * The model's range, filter and view-independent arguments are kept; the question's words decide
 * the rest. Nothing changes for a question with no intent.
 */
data class QuestionIntent(
    val direction: QueryDirection? = null,
    val metric: QueryMetric? = null,
    val per: QueryPer? = null,
    val groupBy: QueryGroup? = null,
    val kind: QueryKind? = null,
    val sort: QuerySort? = null,
    val limit: Int? = null,
    val vs: QueryVs? = null,
    val amountMin: Long? = null,
    val amountMax: Long? = null,
    /** Categories and merchants the question leaves out ("excluding rent"), as a filter. */
    val exclude: JsonObject? = null,
    /** A filter the question names and the model may not write ("abroad": not the home currency). */
    val excludeCurrencies: List<String> = emptyList(),
    /** A range to use when the question names none ("which month did I spend the most in": this year). */
    val defaultRange: String? = null,
    /** The question's words for it, for the result and the answer check: "average per week". */
    val words: List<String> = emptyList(),
    /** The question asks "how much": rows from `list_transactions` aren't the answer, a total is. */
    val howMuch: Boolean = false,
    /** Channels the question limits itself to ("which card": credit and debit cards). */
    val channels: List<String> = emptyList(),
) {
    /** No intent beyond, perhaps, "how much" (which only turns a list into a total). */
    val isEmpty: Boolean get() = copy(howMuch = false, words = emptyList()) == NONE

    /** [call] as the `query_money` call the question needs; unchanged when it has no intent or isn't a spend call. */
    @Suppress("CyclomaticComplexMethod") // One argument per line: the question's value, else the model's.
    fun apply(call: ToolCall, periodNamed: Boolean): ToolCall {
        if (!converts(call)) return call
        val args = call.args
        val range = if (!periodNamed && defaultRange != null) {
            JsonPrimitive(defaultRange)
        } else {
            args["range"] ?: args["range_a"] ?: JsonPrimitive(defaultRange ?: "this_month")
        }
        // A kind is read on its own transactions: the model's channel ("cash") would hide an ATM withdrawal.
        val modelFilter = (args["filter"] as? JsonObject)?.let { if (kind != null) JsonObject(it - "channels") else it }
        val out = linkedMapOf<String, JsonElement>("range" to range)
        listOf(
            "direction" to (direction?.wire ?: args.wire("direction"))?.takeIf { it != QueryDirection.OUT.wire },
            "metric" to (metric?.wire ?: args.wire("metric"))?.takeIf { it != QueryMetric.SUM.wire },
            "per" to (per?.wire ?: args.wire("per")),
            // "my 3 biggest spends" are rows: the model's category breakdown isn't the answer.
            "group_by" to (groupBy?.wire ?: args.wire("group_by")?.takeIf { limit == null }),
            "kind" to (kind?.wire ?: args.wire("kind")),
            "sort" to (sort?.wire ?: args.wire("sort")),
            "vs" to (vs?.wire ?: args.wire("vs")),
        ).forEach { (key, value) -> value?.let { out[key] = JsonPrimitive(it) } }
        withChannels(includeFilter(modelFilter))?.let { out["filter"] = it }
        excludeFilter(args["exclude"] as? JsonObject)?.let { out["exclude"] = it }
        listOf(
            "amount_min" to (amountMin ?: args.long("amount_min")),
            "amount_max" to (amountMax ?: args.long("amount_max")),
            "limit" to (limit?.toLong() ?: args.long("limit")),
        ).forEach { (key, value) -> value?.let { out[key] = JsonPrimitive(it) } }
        return ToolCall(ToolSchemas.QUERY_MONEY, JsonObject(out))
    }

    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.content?.toLongOrNull()

    /** Whether a call to [tool] becomes `query_money` for this intent. */
    private fun converts(call: ToolCall): Boolean = converts(call.name, "filter" in call.args)

    private fun converts(tool: String, filtered: Boolean): Boolean = when {
        // "How much have I sent to Neha" listed with no filter: a total of everything would be worse than the rows.
        isEmpty -> howMuch && tool == ToolSchemas.LIST_TRANSACTIONS && filtered

        tool in CONVERTIBLE -> true

        // Cash withdrawn isn't only the untracked part; refunds received aren't only the pending ones.
        tool == ToolSchemas.GET_UNEXPLAINED_OUTFLOWS -> kind == QueryKind.CASH

        tool == ToolSchemas.GET_PENDING_REFUNDS -> kind == QueryKind.REFUND || kind == QueryKind.FAILED

        // "average spend per day" isn't what is safe to spend each day.
        tool == ToolSchemas.GET_SAFE_TO_SPEND -> metric == QueryMetric.AVG

        else -> false
    }

    /** [filter] with the question's [channels], which replace any the model wrote. */
    private fun withChannels(filter: JsonObject?): JsonObject? = if (channels.isEmpty()) {
        filter
    } else {
        JsonObject(filter.orEmpty() + (FilterKey.CHANNELS.wire to JsonArray(channels.map(::JsonPrimitive))))
    }

    /** The model's filter less what the question leaves out: "excluding rent" written as rent only. */
    private fun includeFilter(model: JsonObject?): JsonObject? {
        model ?: return null
        val left = exclude.orEmpty().mapValues { (_, v) -> (v as JsonArray).toSet() }
        val kept = model.mapValues { (key, values) ->
            val out = left[key].orEmpty()
            (values as? JsonArray)?.let { JsonArray(it.filterNot { v -> v in out }) } ?: values
        }.filterValues { it !is JsonArray || it.isNotEmpty() }
        return JsonObject(kept).takeIf { it.isNotEmpty() }
    }

    private fun excludeFilter(model: JsonObject?): JsonObject? {
        val merged = (model.orEmpty().keys + exclude.orEmpty().keys).associateWith { key ->
            JsonArray(
                ((model?.get(key) as? JsonArray).orEmpty() + (exclude?.get(key) as? JsonArray).orEmpty()).distinct(),
            )
        }.toMutableMap()
        if (excludeCurrencies.isNotEmpty()) {
            merged[FilterKey.CURRENCIES.wire] = JsonArray(
                ((merged[FilterKey.CURRENCIES.wire]).orEmpty() + excludeCurrencies.map(::JsonPrimitive)).distinct(),
            )
        }
        return JsonObject(merged).takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.wire(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    companion object {
        val NONE = QuestionIntent()

        /** Calls that answer "how much": the question's intent may turn them into `query_money`. */
        val CONVERTIBLE = setOf(
            ToolSchemas.GET_TOTAL_SPEND,
            ToolSchemas.LIST_TRANSACTIONS,
            ToolSchemas.COMPARE_PERIODS,
            ToolSchemas.QUERY_MONEY,
        )
    }
}

/**
 * Reads a [QuestionIntent] from a question's words (English), with its resolved [terms] (for
 * what "excluding" leaves out) and the ledger's [homeCurrency] (for "abroad").
 */
@Suppress("MagicNumber") // Regex group numbers.
class QuestionIntentParser(private val homeCurrency: String) {

    @Suppress("CyclomaticComplexMethod", "LongMethod") // One rule per kind of words, read in order.
    fun parse(question: String, terms: QuestionTerms = QuestionTerms.NONE): QuestionIntent {
        val q = normalize(question)
        val words = mutableListOf<String>()
        fun has(regex: Regex) = regex.find(q)?.also { words += it.value.trim() } != null

        var metric: QueryMetric? = null
        var per: QueryPer? = null
        var direction: QueryDirection? = null
        var group: QueryGroup? = null
        var kind: QueryKind? = null
        var sort: QuerySort? = null
        var limit: Int? = null
        var vs: QueryVs? = null
        var defaultRange: String? = null
        var amountMin: Long? = null
        var amountMax: Long? = null
        var purchaseOnly = false

        if (has(AVERAGE)) {
            metric = QueryMetric.AVG
            per = when {
                PER_TXN.containsMatchIn(q) -> null
                DAY.containsMatchIn(q) -> QueryPer.DAY
                WEEK.containsMatchIn(q) -> QueryPer.WEEK
                MONTH.containsMatchIn(q) -> QueryPer.MONTH
                else -> null
            }
        }
        if (has(MEDIAN)) metric = QueryMetric.MEDIAN
        if (has(SHARE)) metric = QueryMetric.SHARE
        if (metric == null && has(COUNT)) metric = QueryMetric.COUNT

        val topMonth = TOP_MONTH.find(q)
        val lowMonth = LOW_MONTH.find(q)
        when {
            topMonth != null -> {
                words += topMonth.value.trim()
                group = QueryGroup.MONTH
                sort = QuerySort.LARGEST
                defaultRange = THIS_YEAR
            }

            lowMonth != null -> {
                words += lowMonth.value.trim()
                group = QueryGroup.MONTH
                sort = QuerySort.SMALLEST
                defaultRange = THIS_YEAR
            }

            has(TREND) -> {
                group = QueryGroup.MONTH
                defaultRange = THIS_YEAR
            }
        }
        // "my top 5 merchants", "share of my top 3 categories": the biggest groups, not single payments.
        var cardsOnly = false
        TOP_GROUP.find(q)?.takeIf { group == null }?.let { m ->
            words += m.value.trim()
            val noun = m.groupValues[3]
            group = if (noun.startsWith("categor")) QueryGroup.CATEGORY else QueryGroup.MERCHANT
            sort = QuerySort.LARGEST
            limit = m.groupValues[1].ifEmpty { m.groupValues[2] }.let { NUMBERS[it] ?: it.toIntOrNull() }
                ?: if (noun.endsWith("s") || noun == "categories") TOP_GROUPS else 1
        }
        // "which card do I use least": how often each card is used, cards only.
        CARD_USE.find(q)?.takeIf { group == null }?.let { m ->
            words += m.value.trim()
            group = QueryGroup.INSTRUMENT
            metric = QueryMetric.COUNT
            val least = m.groupValues[2] in LEAST_WORDS || m.groupValues[3] in LEAST_WORDS
            sort = if (least) QuerySort.SMALLEST else QuerySort.LARGEST
            cardsOnly = m.groupValues[1].startsWith("card")
            defaultRange = THIS_YEAR
        }
        // "biggest payments this week" with no number is a list, as list_transactions gives it.
        val top = TOP.find(q)?.takeIf { m ->
            m.groupValues[1].isNotEmpty() || m.groupValues[2].isNotEmpty() ||
                !m.groupValues[3].endsWith("s")
        }
        if (top != null && group == null && metric == null) {
            words += top.value.trim()
            val n = top.groupValues[1].ifEmpty { top.groupValues[2] }.let { NUMBERS[it] ?: it.toIntOrNull() } ?: 1
            sort = QuerySort.LARGEST
            limit = n
            metric = if (n == 1) QueryMetric.MAX else null
        }
        if (has(WEEKEND)) group = QueryGroup.WEEKDAY
        // "food vs shopping", "bhookh express vs tiffintrail": the question's terms side by side.
        val sides = terms.terms.count { it.includedCategories.isNotEmpty() || it.includedMerchants.isNotEmpty() }
        val versus = !terms.except && sides >= 2
        if (group == null && versus && has(VERSUS)) group = QueryGroup.TERM

        val spendWords = SPEND_WORDS.containsMatchIn(q)
        when {
            has(INTEREST) -> kind = QueryKind.INTEREST

            has(SAVE) -> direction = QueryDirection.BOTH

            has(INCOME_VS_SPEND) -> direction = QueryDirection.BOTH

            has(TOP_PAYER) -> {
                direction = QueryDirection.IN
                group = QueryGroup.MERCHANT
                sort = QuerySort.LARGEST
            }

            // "since my salary came in" asks about spending.
            !spendWords && has(INCOME) -> direction = QueryDirection.IN
        }
        // Whether a refund or failed payment came back is get_pending_refunds' question.
        val pending = PENDING.containsMatchIn(q)
        when {
            has(CASH) -> kind = QueryKind.CASH
            !pending && has(REFUND) -> kind = QueryKind.REFUND
            !pending && has(FAILED) -> kind = QueryKind.FAILED
            has(OWN_TRANSFER) -> kind = QueryKind.TRANSFER
            has(INVESTED) -> kind = QueryKind.INVESTMENT
        }
        if (has(USUAL)) vs = QueryVs.USUAL

        LOOKUP.find(q)?.let { m ->
            words += m.value.trim()
            amount(m.groupValues[1], m.groupValues[2])?.let {
                amountMin = it
                amountMax = it
            }
            sort = QuerySort.LATEST
            limit = LOOKUP_ROWS
        }
        // "when did I last pay the electricity bill": the latest few payments, each with its payee, date
        // and amount as the app writes them; the model's list of one "this month" gave a phone recharge.
        if (sort == null && has(LAST_PAID)) {
            sort = QuerySort.LATEST
            limit = LOOKUP_ROWS
            defaultRange = LAST_PAID_RANGE
        }
        if (amountMin == null) {
            BETWEEN_AMOUNTS.find(q)?.let { m ->
                words += m.value.trim()
                amountMin = amount(m.groupValues[1], m.groupValues[2])
                amountMax = amount(m.groupValues[3], m.groupValues[4])
            }
        }
        if (amountMin ==
            null
        ) {
            OVER.find(q)?.let { m ->
                words += m.value.trim()
                amountMin =
                    amount(m.groupValues[2], m.groupValues[3])
            }
        }
        if (amountMax ==
            null
        ) {
            UNDER.find(q)?.let { m ->
                words += m.value.trim()
                amountMax =
                    amount(m.groupValues[2], m.groupValues[3])
            }
        }

        // "largest purchase": purchases, not EMIs, rent or charges.
        if (top != null && top.groupValues[3].startsWith("purchase")) {
            purchaseOnly = true
        }
        val exclude = merge(excluded(question, terms), if (purchaseOnly) NOT_PURCHASES else null)
        if (exclude != null) words += "excluding"
        val abroad = if (!INCLUDED.containsMatchIn(q) && has(ABROAD)) listOf(homeCurrency) else emptyList()

        return QuestionIntent(
            direction = direction,
            metric = metric,
            per = per,
            groupBy = group,
            kind = kind,
            sort = sort,
            limit = limit,
            vs = vs,
            amountMin = amountMin,
            amountMax = amountMax,
            exclude = exclude,
            excludeCurrencies = abroad,
            defaultRange = defaultRange ?: averageRange(metric, per),
            words = words,
            howMuch = HOW_MUCH.containsMatchIn(q) && !SHOW.containsMatchIn(q),
            channels = if (cardsOnly) CARD_CHANNELS else emptyList(),
        ).let { if (it.copy(words = emptyList()) == QuestionIntent.NONE) QuestionIntent.NONE else it }
    }

    /**
     * An average with no period named is over enough of its unit to mean something: a month's
     * over the last 90 days, a week's or a day's over the last 30, one transaction's over the year.
     */
    private fun averageRange(metric: QueryMetric?, per: QueryPer?): String? = when {
        metric != QueryMetric.AVG -> null
        per == QueryPer.MONTH -> "last_90_days"
        per != null -> "last_30_days"
        else -> THIS_YEAR
    }

    private fun merge(a: JsonObject?, b: JsonObject?): JsonObject? {
        if (a == null || b == null) return a ?: b
        val keys = a.keys + b.keys
        return JsonObject(
            keys.associateWith { k ->
                JsonArray(((a[k] as? JsonArray).orEmpty() + (b[k] as? JsonArray).orEmpty()).distinct())
            },
        )
    }

    /** The terms that come after a word that leaves something out ("excluding rent and emi"), as a filter. */
    private fun excluded(question: String, terms: QuestionTerms): JsonObject? {
        val lower = question.lowercase()
        val at = EXCEPT_WORDS.find(lower)?.range?.first?.takeIf { terms.except } ?: return null
        val after = terms.terms.filter { lower.indexOf(it.phrase.lowercase()) >= at }
        val categories = after.flatMap { it.categories }.distinct()
        val merchants = after.flatMap { it.merchants }.distinct()
        return JsonObject(
            buildMap {
                if (categories.isNotEmpty()) put(FilterKey.CATEGORIES.wire, JsonArray(categories.map(::JsonPrimitive)))
                if (merchants.isNotEmpty()) put(FilterKey.MERCHANTS.wire, JsonArray(merchants.map(::JsonPrimitive)))
            },
        ).takeIf { it.isNotEmpty() }
    }

    /** [question] in lower case, words only, with a space at each end: " how much over 5000 ". */
    private fun normalize(question: String): String {
        val words = question.lowercase().replace('’', '\'').replace(DIGIT_COMMA, "").replace(NOT_WORD, " ")
        return " " + words.replace(SPACES, " ").trim() + " "
    }

    /** "5,000" or "10k" as whole units. */
    private fun amount(digits: String, scale: String): Long? {
        val n = digits.replace(",", "").toLongOrNull() ?: return null
        return when (scale) {
            "k" -> n * THOUSAND
            else -> n
        }
    }

    private companion object {
        const val THIS_YEAR = "this_year"
        const val THOUSAND = 1_000L
        const val LOOKUP_ROWS = 5

        val NUMBERS = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "ten" to 10)

        // An amount as typed, in any currency: "5000", "5,000", "10k". Region words for large amounts
        // belong to the packs.
        private const val AMT = """(\d+)\s?(k)?\b"""

        val AVERAGE = Regex(""" (average|avg|mean|on average|weekwise|week wise|monthwise|month wise|daily average) """)
        val PER_TXN =
            Regex(
                """ (per transaction|per order|per purchase|per ride|of a ride|cost of a|per bill|each transaction) """,
            )
        val DAY = Regex(""" (per day|a day|each day|daily|day) """)
        val WEEK = Regex(""" (per week|a week|each week|weekly|weekwise|week wise|week) """)
        val MONTH = Regex(""" (per month|a month|each month|monthly|monthwise|month wise|month) """)
        val MEDIAN = Regex(""" median """)
        val SHARE = Regex(""" (what share|share of|what percent|what percentage|percentage of|what %|% of) """)
        val COUNT = Regex(""" (how many|how often|number of|count of) """)
        val TOP_MONTH =
            Regex(
                """ (which month|what month)\b.*\b(most|highest|biggest)|most expensive month|(highest|""" +
                    """biggest) (spending )?month """,
            )
        val LOW_MONTH =
            Regex(
                """ (which month|what month)\b.*\b(cheapest|least|lowest)|cheapest month|(lowest|""" +
                    """least) (spending )?month """,
            )
        val TREND =
            Regex(
                """ (month by month|monthly trend|spending trend|trend|month wise|monthwise breakdown|""" +
                    """per month for) """,
            )
        val TOP =
            Regex(
                """ (?:my )?(?:top|(\d+|one|two|three|four|five|ten) (?:biggest|largest|highest)|biggest|""" +
                    """largest|most expensive|highest) ?(\d+|one|two|three|four|five|""" +
                    """ten)? ?(?:single )?(purchase|purchases|expense|expenses|spend|spends|order|orders|""" +
                    """transaction|transactions|payment|payments|charge|charges|bill|bills)? """,
            )
        val WEEKEND = Regex(""" (weekends?|weekdays?) """)
        val SAVE =
            Regex(
                """ ((did|have|had) (i|we) (save|saved)|saved anything|save anything|savings rate|""" +
                    """how much .*\bsaved) """,
            )
        val SPEND_WORDS = Regex(""" (spent|spend|spending|went|go|going|gone|cost|bought|tax) """)
        val PENDING = Regex(""" (pending|come back|came back|back yet|still|not back|got the|get the) """)
        val INCOME_VS_SPEND =
            Regex(
                """ (income|earnings|money in) (vs|versus|and|against|compared to) (spending|spend|expenses|""" +
                    """money out) """,
            )
        val INTEREST =
            Regex(
                """ interest (did|has|have)? ?(my|the)? ?(savings|account|fd)?.*\b(earn|earned|get|got|""" +
                    """credited) | interest earned """,
            )
        val TOP_PAYER = Regex(""" who (paid|pays|sent|sends) me (the )?most """)
        val INCOME =
            Regex(
                """ (earn|earned|earning|earnings|income|salary|came in|come in|money in|paid me|pay me|""" +
                    """sent me|send me|received|receive|got paid|pocket money|credited|credits) """,
            )
        val CASH = Regex(""" (cash withdraw\w*|withdr[ae]w\w* cash|withdraw\w*|atm) """)
        val REFUND = Regex(""" (refunds|refunded|money back) """)
        val FAILED = Regex(""" (failed|declined|bounced) (payments?|transactions?|debits?) """)
        val OWN_TRANSFER = Regex(
            """ (between my own accounts|my own accounts|own account|self transfer|moved between|""" +
                """my other accounts?|to my other|moved to my) """,
        )
        val INVESTED = Regex(""" (invest|invested|investing|investment|investments|sips?|mutual funds?) """)
        val DIGIT_COMMA = Regex("""(?<=\d),(?=\d)""")
        val NOT_WORD = Regex("""[^a-z0-9%' ]+""")
        val SPACES = Regex("""\s+""")
        val VERSUS = Regex(""" (vs|versus|compared to|compared with|or) """)
        val HOW_MUCH = Regex(""" (how much|total|in total|sum of) """)
        val SHOW = Regex(""" (show|list|which|what were|what did i buy) """)
        val NOT_PURCHASES = JsonObject(
            mapOf(
                FilterKey.CATEGORIES.wire to
                    JsonArray(listOf("emi_loans", "rent", "fees_interest").map(::JsonPrimitive)),
            ),
        )
        val INCLUDED = Regex(""" (included|including|counting|with the) """)
        val USUAL = Regex(""" (usual|normal|typical|typically|as usual) """)
        val ABROAD =
            Regex(
                """ (spends?|spending|spent|purchases?|payments?) (abroad|overseas)|(foreign|international|""" +
                    """overseas) (spends?|spending|purchases?) """,
            )

        /** A monthly bill is in it three times; older payments need the question to name a period. */
        const val LAST_PAID_RANGE = "last_90_days"
        val LAST_PAID = Regex(
            """ (when did (i|we) last|when was (my|our|the) last|last time (i|we)|when did (i|we) (\w+ ){1,5}last) """,
        )
        const val TOP_GROUPS = 5
        val TOP_GROUP = Regex(
            """ (?:my )?(?:top|(\d+|one|two|three|four|five|ten) (?:biggest|largest)|biggest|largest) ?""" +
                """(\d+|one|two|three|four|five|ten)? ?(merchants?|payees?|shops?|stores?|categories|category) """,
        )
        val CARD_USE = Regex(
            """ (?:which|what) (cards?|accounts?) (?:do|did|have) (?:i|we) (?:use|used|pay with|paid with) """ +
                """(?:the )?(?:(most|least|more|less) )?(often|most|least)? ?""",
        )
        val LEAST_WORDS = setOf("least", "less")
        val CARD_CHANNELS = listOf(ToolChannel.CREDIT_CARD.wire, ToolChannel.DEBIT_CARD.wire)
        val LOOKUP = Regex(""" (?:that|the) $AMT (?:charge|payment|debit|transaction|spend|deduction) """)
        val BETWEEN_AMOUNTS = Regex(""" between $AMT and $AMT """)
        val OVER = Regex(""" (over|above|more than|greater than|bigger than|exceeding) $AMT """)
        val UNDER = Regex(""" (under|below|less than|smaller than) $AMT """)
        val EXCEPT_WORDS =
            Regex("""\b(except|excluding|without|apart from|other than|not counting|besides|minus|but not)\b""")
    }
}
