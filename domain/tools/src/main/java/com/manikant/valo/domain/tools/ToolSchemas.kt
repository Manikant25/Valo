package com.manikant.valo.domain.tools

import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.SpendChannel
import com.manikant.valo.domain.ledger.merchant.Categories
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A closed list of values an argument or filter key takes, with the names the model writes. */
enum class ToolEnum(val wire: String, val values: List<String>) {
    RANGE("range", NamedRange.entries.map { it.wire }),
    VIEW("view", ToolView.entries.map { it.wire }),
    GROUP_BY("group_by", GroupBy.entries.map { it.wire }),
    CATEGORY("category", Categories.ALL),
    CHANNEL("channel", ToolChannel.entries.map { it.wire }),
    DIRECTION("direction", QueryDirection.entries.map { it.wire }),
    METRIC("metric", QueryMetric.entries.map { it.wire }),
    PER("per", QueryPer.entries.map { it.wire }),
    QUERY_GROUP("query_group", QueryGroup.entries.map { it.wire }),
    KIND("kind", QueryKind.entries.map { it.wire }),
    SORT("sort", QuerySort.entries.map { it.wire }),
    VS("vs", QueryVs.entries.map { it.wire }),
}

/** `view`: what a total counts (PROJECT §6). */
enum class ToolView(val wire: String) {
    SPENT("spent"),
    CASH_FLOW("cash_flow"),
    ;

    companion object {
        fun fromWire(wire: String): ToolView? = entries.firstOrNull { it.wire == wire }
    }
}

/** `group_by`: how a total is broken down. */
enum class GroupBy(val wire: String) {
    CHANNEL("channel"),
    CATEGORY("category"),
    MERCHANT("merchant"),
    INSTRUMENT("instrument"),
    CURRENCY("currency"),
    ;

    companion object {
        fun fromWire(wire: String): GroupBy? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * The `channel` enum: how money left, region-neutral. A pack names them for its users (an
 * account payment is a bank transfer in one country and an instant payment app in another).
 */
enum class ToolChannel(val wire: String, val spendChannel: SpendChannel) {
    CREDIT_CARD("credit_card", SpendChannel.CREDIT_CARD),
    BNPL("bnpl", SpendChannel.BNPL),

    /** Transfers and instant payments straight from a bank account. */
    ACCOUNT("account", SpendChannel.ACCOUNT),
    DEBIT_CARD("debit_card", SpendChannel.DEBIT_CARD),

    /** Prepaid balances: wallets and stored-value accounts. */
    STORED_VALUE("stored_value", SpendChannel.UPI_LITE_WALLET),
    CASH("cash", SpendChannel.CASH),
    ;

    companion object {
        fun fromWire(wire: String): ToolChannel? = entries.firstOrNull { it.wire == wire }

        fun of(channel: SpendChannel): ToolChannel = entries.first { it.spendChannel == channel }
    }
}

/** The kinds of argument a tool takes. [wire] is the type name in `evals/seeds/tools.json`. */
enum class ArgType(val wire: String) {
    ENUM("enum"),
    INTEGER("integer"),

    /** An instrument id from the ledger. */
    INSTRUMENT("instrument"),

    /** A goal id. */
    GOAL("goal"),

    /** An ISO 4217 code such as "EUR". */
    CURRENCY("currency"),
    FILTER("filter"),
}

/** One argument of a tool. */
data class ArgSpec(
    val name: String,
    val type: ArgType,
    val required: Boolean = false,
    /** The values an [ArgType.ENUM] takes. */
    val enum: ToolEnum? = null,
    val minimum: Long? = null,
    val maximum: Long? = null,
    /** What an [ArgType.INTEGER] counts, for the model and the evals. */
    val unit: String? = null,
    /**
     * Written by Kotlin from the question's words ([QuestionIntent]), never by the model: left
     * out of the prompt's tool list and the grammar, so the floor model reads no more, and
     * checked like any other argument.
     */
    val hidden: Boolean = false,
) {
    init {
        require((type == ArgType.ENUM) == (enum != null)) { "$name: an enum argument needs its values, others none" }
    }
}

/**
 * One tool: its name, what it returns and its arguments. [hint] says, in the prompt's tool list,
 * which questions it answers; only tools the model confuses with another have one, since every
 * word of the list is read before each question.
 */
data class ToolSpec(
    val name: String,
    val returns: String,
    val args: List<ArgSpec> = emptyList(),
    val hint: String? = null,
    /**
     * Called by Kotlin, never picked by the model: out of the prompt's tool list and the grammar.
     * `query_money` is one (#270): the question's words ([QuestionIntent]) turn the model's spend
     * call into it, which costs the floor model no prompt tokens and no arguments to fill.
     */
    val hidden: Boolean = false,
) {
    fun arg(name: String): ArgSpec? = args.firstOrNull { it.name == name }
}

/**
 * The keys a `filter` object may have; each is a non-empty list of strings. [CATEGORIES] and
 * [MERCHANTS] together say what was bought (a transaction matching either is in); each of the
 * other keys narrows that.
 */
enum class FilterKey(val wire: String, val enum: ToolEnum?) {
    CATEGORIES("categories", ToolEnum.CATEGORY),

    /** Merchant display names, as the snapshot or the retriever gave them. */
    MERCHANTS("merchants", null),

    /** Instrument ids from the ledger. */
    INSTRUMENTS("instruments", null),
    CHANNELS("channels", ToolEnum.CHANNEL),

    /** ISO 4217 codes. */
    CURRENCIES("currencies", null),
    ;

    companion object {
        fun fromWire(wire: String): FilterKey? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * The assistant's tools (PROJECT §7), and the single source of truth for them: the prompt's tool
 * list ([promptList]), the grammar for constrained decoding ([jsonSchema]) and the Python evals'
 * `evals/seeds/tools.json` ([seedsJson]) are all generated from [tools].
 *
 * The model never writes calendar dates or adds amounts: ranges are enums resolved by Kotlin, and
 * fuzzy words become exact filters before a tool runs.
 */
object ToolSchemas {

    const val GET_TOTAL_SPEND = "get_total_spend"
    const val COMPARE_PERIODS = "compare_periods"
    const val GET_OWED = "get_owed"
    const val GET_UPCOMING_DUES = "get_upcoming_dues"
    const val GET_SAFE_TO_SPEND = "get_safe_to_spend"
    const val EXPLAIN_BALANCE_CHANGE = "explain_balance_change"
    const val CHECK_AFFORDABILITY = "check_affordability"
    const val GET_GOAL_STATUS = "get_goal_status"
    const val SIMULATE_CUT = "simulate_cut"
    const val GET_RECURRING = "get_recurring"
    const val GET_PENDING_REFUNDS = "get_pending_refunds"
    const val GET_AVOIDABLE_COSTS = "get_avoidable_costs"
    const val GET_UNEXPLAINED_OUTFLOWS = "get_unexplained_outflows"
    const val LIST_TRANSACTIONS = "list_transactions"
    const val QUERY_MONEY = "query_money"

    /**
     * Which questions `query_money` answers (#270): the ones the single-purpose tools can't say.
     * Short, since every question reads it.
     */
    private const val QUERY_HINT = "averages, biggest, counts, money in, savings, excluding"

    /**
     * "Why is my balance low", "where did the money go": the model read these as spend questions
     * (#141). A balance falls by more than spending (card bills, EMIs, transfers), and only this
     * tool reconciles it. Short, since every question reads it: the filter line was cut to pay for it.
     * The bracket says what `instrument` takes: without it, a question about one account ("the
     * Kestrel account") went to a spend or list call with an instruments filter, or dropped the
     * account (#141). PromptBuilder's rules were trimmed to pay for it.
     */
    private const val BALANCE_HINT = "why balance fell, where money went (instrument = account id)"

    private const val WHOLE_UNITS = "whole units of the currency, as the user said them; Kotlin converts to minor units"

    /** `list_transactions` returns at most this many rows. */
    const val MAX_LIST_LIMIT = 20L

    private val range = ArgSpec("range", ArgType.ENUM, required = true, enum = ToolEnum.RANGE)
    private val view = ArgSpec("view", ArgType.ENUM, required = true, enum = ToolEnum.VIEW)
    private val filter = ArgSpec("filter", ArgType.FILTER)
    private val goal = ArgSpec("goal_id", ArgType.GOAL)

    val tools: List<ToolSpec> = listOf(
        ToolSpec(
            GET_TOTAL_SPEND,
            "Total, breakdown, coverage %, transaction count",
            listOf(range, view, ArgSpec("group_by", ArgType.ENUM, enum = ToolEnum.GROUP_BY), filter),
        ),
        ToolSpec(
            COMPARE_PERIODS,
            "Both totals, change, change %",
            listOf(range.copy(name = "range_a"), range.copy(name = "range_b"), view, filter),
        ),
        ToolSpec(GET_OWED, "Per card and BNPL: billed due, unbilled, due dates"),
        ToolSpec(GET_UPCOMING_DUES, "Card bills, BNPL, EMIs, AutoPay and subscriptions, in date order", listOf(range)),
        ToolSpec(GET_SAFE_TO_SPEND, "Today's amount, plus the inputs (balances, dues, goal savings, days to payday)"),
        ToolSpec(
            EXPLAIN_BALANCE_CHANGE,
            "Largest outflows by kind (bill payments, EMIs, failed debits, purchases)",
            listOf(ArgSpec("instrument", ArgType.INSTRUMENT), range),
            hint = BALANCE_HINT,
        ),
        ToolSpec(
            CHECK_AFFORDABILITY,
            "New safe-to-spend, goal delay in days",
            listOf(
                ArgSpec(
                    "amount",
                    ArgType.INTEGER,
                    required = true,
                    minimum = 1,
                    unit = "whole units of the currency, as the user said them; Kotlin converts to minor units",
                ),
                ArgSpec("currency", ArgType.CURRENCY),
                goal,
            ),
        ),
        ToolSpec(GET_GOAL_STATUS, "Progress, required monthly saving, projected date", listOf(goal)),
        ToolSpec(
            SIMULATE_CUT,
            "Monthly saving, new goal date",
            listOf(
                filter.copy(required = true),
                ArgSpec("percent", ArgType.INTEGER, required = true, minimum = 1, maximum = 100),
                goal,
            ),
        ),
        ToolSpec(GET_RECURRING, "Subscriptions, EMIs and mandates, with price changes and next dates"),
        ToolSpec(GET_PENDING_REFUNDS, "Failed debits and returns without a matched credit, with days waiting"),
        ToolSpec(GET_AVOIDABLE_COSTS, "Interest, late fees, FX markup, convenience fees", listOf(range)),
        ToolSpec(
            GET_UNEXPLAINED_OUTFLOWS,
            "ATM cash, stored-value and wallet top-ups not yet accounted for",
            listOf(range),
            hint = "untracked",
        ),
        ToolSpec(
            QUERY_MONEY,
            "The figure asked for, with the period, filters and metric used; rows or groups when asked",
            listOf(
                range,
                ArgSpec("metric", ArgType.ENUM, enum = ToolEnum.METRIC),
                ArgSpec("per", ArgType.ENUM, enum = ToolEnum.PER),
                ArgSpec("direction", ArgType.ENUM, enum = ToolEnum.DIRECTION),
                filter,
                ArgSpec("exclude", ArgType.FILTER),
                ArgSpec("group_by", ArgType.ENUM, enum = ToolEnum.QUERY_GROUP, hidden = true),
                ArgSpec("amount_min", ArgType.INTEGER, minimum = 0, unit = WHOLE_UNITS, hidden = true),
                ArgSpec("amount_max", ArgType.INTEGER, minimum = 0, unit = WHOLE_UNITS, hidden = true),
                ArgSpec("kind", ArgType.ENUM, enum = ToolEnum.KIND, hidden = true),
                ArgSpec("sort", ArgType.ENUM, enum = ToolEnum.SORT, hidden = true),
                ArgSpec("limit", ArgType.INTEGER, minimum = 1, maximum = MAX_LIST_LIMIT, hidden = true),
                ArgSpec("vs", ArgType.ENUM, enum = ToolEnum.VS, hidden = true),
            ),
            hint = QUERY_HINT,
            hidden = true,
        ),
        ToolSpec(
            LIST_TRANSACTIONS,
            "Rows for 'show me' requests (display only, never for adding up)",
            listOf(range, filter, ArgSpec("limit", ArgType.INTEGER, minimum = 1, maximum = MAX_LIST_LIMIT)),
        ),
    )

    private val byName = tools.associateBy { it.name }

    fun tool(name: String): ToolSpec? = byName[name]

    /**
     * The compact tool list for the system prompt: one line per tool (`name(arg, optional?)`) and
     * one per enum. Kept short because every token of it is read before each question.
     */
    fun promptList(): String = buildString {
        appendLine("Tools:")
        val visible = tools.filterNot { it.hidden }
        visible.forEach { tool ->
            val args = tool.args.filterNot {
                it.hidden
            }.joinToString(", ") { if (it.required) it.name else "${it.name}?" }
            appendLine("- ${tool.name}($args)" + tool.hint?.let { ": $it" }.orEmpty())
        }
        appendLine("Values:")
        val shown = visible.flatMap { it.args }.filterNot { it.hidden }.mapNotNull { it.enum }.toSet() +
            FilterKey.entries.mapNotNull { it.enum }
        ToolEnum.entries.filter { it in shown }.forEach { appendLine("- ${it.wire}: ${it.values.joinToString("|")}") }
        append("""- filter: {"categories": ["emi_loans"]}; keys """)
        append(FilterKey.entries.joinToString(", ") { it.wire })
    }

    /**
     * A JSON Schema every valid call matches, for grammar-constrained decoding: one alternative per
     * tool, `{"tool": <name>, "args": {...}}` with no other keys. Ids (instruments, goals,
     * merchants) are free strings here; [ToolArgsValidator] checks them against the ledger.
     * Categories are the v1 ones and [extraCategories]: the user's own, for the ledger asked about.
     */
    fun jsonSchema(extraCategories: Collection<String> = emptyList()): JsonObject = buildJsonObject {
        putJsonArray("anyOf") {
            tools.filterNot { it.hidden }.forEach { tool ->
                addJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("tool") { putJsonArray("enum") { add(tool.name) } }
                        put("args", argsSchema(tool, extraCategories))
                    }
                    putJsonArray("required") {
                        add("tool")
                        add("args")
                    }
                    put("additionalProperties", false)
                }
            }
        }
    }

    private fun argsSchema(tool: ToolSpec, extraCategories: Collection<String>): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            tool.args.filterNot { it.hidden }.forEach { put(it.name, argSchema(it, extraCategories)) }
        }
        putJsonArray("required") { tool.args.filter { it.required }.forEach { add(it.name) } }
        put("additionalProperties", false)
    }

    private fun argSchema(arg: ArgSpec, extraCategories: Collection<String>): JsonObject = when (arg.type) {
        ArgType.ENUM -> enumSchema(checkNotNull(arg.enum))

        ArgType.INTEGER -> buildJsonObject {
            put("type", "integer")
            arg.minimum?.let { put("minimum", it) }
            arg.maximum?.let { put("maximum", it) }
        }

        ArgType.INSTRUMENT, ArgType.GOAL -> buildJsonObject { put("type", "string") }

        ArgType.CURRENCY -> buildJsonObject {
            put("type", "string")
            put("pattern", "^[A-Z]{3}$")
        }

        ArgType.FILTER -> buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                FilterKey.entries.forEach { key ->
                    putJsonObject(key.wire) {
                        put("type", "array")
                        put("minItems", 1)
                        val extra = if (key == FilterKey.CATEGORIES) extraCategories else emptyList()
                        put(
                            "items",
                            key.enum?.let { enumSchema(it, extra) } ?: buildJsonObject { put("type", "string") },
                        )
                    }
                }
            }
            put("minProperties", 1)
            put("additionalProperties", false)
        }
    }

    private fun enumSchema(enum: ToolEnum, extra: Collection<String> = emptyList()): JsonObject = buildJsonObject {
        put("type", "string")
        put("enum", JsonArray((enum.values + extra.filterNot { it in enum.values }.sorted()).map(::JsonPrimitive)))
    }

    /**
     * The `enums`, `types` and `tools` sections of `evals/seeds/tools.json`, in the shape
     * `evals/seeds/schema.py` reads. The file's other keys (`version`, `about`, `handlings`) are
     * written by hand.
     */
    fun seedsJson(): JsonObject = buildJsonObject {
        putJsonObject("enums") {
            ToolEnum.entries.forEach { put(it.wire, JsonArray(it.values.map(::JsonPrimitive))) }
        }
        putJsonObject("types") {
            putJsonObject("filter") {
                put(
                    "about",
                    "At least one key. Merchants are display names, instruments are instrument ids from " +
                        "the ledger, currencies are ISO 4217 codes. A transaction in any listed category " +
                        "or at any listed merchant matches; instruments, channels and currencies narrow that.",
                )
                putJsonObject("keys") {
                    FilterKey.entries.forEach { key ->
                        putJsonObject(key.wire) {
                            if (key.enum != null) {
                                put("type", "enum_list")
                                put("enum", key.enum.wire)
                            } else {
                                put("type", "string_list")
                            }
                        }
                    }
                }
            }
        }
        put(
            "tools",
            buildJsonArray {
                tools.forEach { tool ->
                    addJsonObject {
                        put("name", tool.name)
                        put("returns", tool.returns)
                        tool.hint?.let { put("hint", it) }
                        if (tool.hidden) put("hidden", true)
                        putJsonObject("args") { tool.args.forEach { put(it.name, seedArg(it)) } }
                    }
                }
            },
        )
    }

    private fun seedArg(arg: ArgSpec): JsonObject = buildJsonObject {
        put("type", arg.type.wire)
        arg.enum?.let { put("enum", it.wire) }
        arg.minimum?.let { put("minimum", it) }
        arg.maximum?.let { put("maximum", it) }
        if (arg.required) put("required", true)
        arg.unit?.let { put("unit", it) }
        if (arg.hidden) put("hidden", true)
    }
}
