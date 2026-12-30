package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.domain.engines.RangeSpec
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** A tool call as the model wrote it: a tool name and its arguments, not yet checked. */
data class ToolCall(val name: String, val args: JsonObject = JsonObject(emptyMap())) {
    fun toJson(): JsonObject = buildJsonObject {
        put("tool", name)
        put("args", args)
    }
}

/** One thing wrong with a call. [arg] is null for problems with the call as a whole. */
data class ArgProblem(val arg: String?, val problem: String, val allowed: List<String> = emptyList())

/**
 * Why a call can't run, in the shape that goes back to the model for its one retry
 * (PROJECT §8): which arguments are wrong and what they may be.
 */
data class InvalidCall(val tool: String, val problems: List<ArgProblem>) {
    fun toJson(): JsonObject = buildJsonObject {
        put("error", "invalid_arguments")
        put("tool", tool)
        putJsonArray("problems") {
            problems.forEach { problem ->
                addJsonObject {
                    problem.arg?.let { put("arg", it) }
                    put("problem", problem.problem)
                    if (problem.allowed.isNotEmpty()) put("allowed", JsonArray(problem.allowed.map(::JsonPrimitive)))
                }
            }
        }
    }
}

/**
 * The filter of a call, every value checked. Empty lists mean "no restriction on this key". A
 * transaction in any of [categories] or at any of [merchants] matches; the other keys narrow that.
 */
data class ToolFilter(
    val categories: List<String> = emptyList(),
    val merchants: List<String> = emptyList(),
    val instruments: List<String> = emptyList(),
    val channels: List<ToolChannel> = emptyList(),
    val currencies: List<String> = emptyList(),
)

/** A call whose arguments all passed [ToolArgsValidator]; the typed getters can't fail on it. */
class ValidCall internal constructor(val spec: ToolSpec, val call: ToolCall) {
    val name: String get() = spec.name

    fun has(arg: String): Boolean = arg in call.args

    /** The range [arg] names: a [RangeSpec.Named] for a name from the list, else the object's period ([RangeWire]). */
    fun range(arg: String = "range"): RangeSpec = checkNotNull(RangeWire.parse(call.args[arg])) { "$arg was validated" }

    fun view(): ToolView = checkNotNull(ToolView.fromWire(string("view")))

    fun groupBy(): GroupBy? = stringOrNull("group_by")?.let { checkNotNull(GroupBy.fromWire(it)) }

    fun long(arg: String): Long? = (call.args[arg] as? JsonPrimitive)?.longOrNull

    fun stringOrNull(arg: String): String? = (call.args[arg] as? JsonPrimitive)?.contentOrNull

    fun filter(arg: String = "filter"): ToolFilter? {
        val filter = call.args[arg] as? JsonObject ?: return null
        fun list(key: FilterKey) = (filter[key.wire] as? JsonArray).orEmpty().map { (it as JsonPrimitive).content }
        return ToolFilter(
            categories = list(FilterKey.CATEGORIES),
            merchants = list(FilterKey.MERCHANTS),
            instruments = list(FilterKey.INSTRUMENTS),
            channels = list(FilterKey.CHANNELS).map { checkNotNull(ToolChannel.fromWire(it)) },
            currencies = list(FilterKey.CURRENCIES),
        )
    }

    private fun string(arg: String): String = checkNotNull(stringOrNull(arg)) { "$arg was validated as present" }
}

/** The result of checking a call: either it can run, or the problems to feed back to the model. */
sealed interface Validation {
    data class Valid(val call: ValidCall) : Validation

    data class Invalid(val error: InvalidCall) : Validation
}

/**
 * Checks a [ToolCall] against [ToolSchemas] before anything runs (PROJECT §8, "parse, validate and
 * retry once"): a known tool, no unknown arguments, every required one present, enum values from
 * their list, integers in range, ISO currency codes, and instrument and goal ids that exist in
 * the user's ledger ([instruments], [goals]), and categories from [categories]: the v1 ones and
 * those the user made by tagging payees. Merchant names in a filter aren't checked: they come
 * from the retriever or the user's words, and a name that matches nothing gives an empty total.
 *
 * Every problem is reported at once, so one retry can fix them all.
 */
class ToolArgsValidator(
    private val instruments: Set<String>,
    private val goals: Set<String> = emptySet(),
    private val categories: Set<String> = ToolEnum.CATEGORY.values.toSet(),
) {
    fun validate(call: ToolCall): Validation {
        val spec = ToolSchemas.tool(call.name) ?: return Validation.Invalid(
            InvalidCall(
                call.name,
                listOf(ArgProblem(null, "unknown_tool", ToolSchemas.tools.map { it.name })),
            ),
        )
        val problems = buildList {
            call.args.keys.filter { spec.arg(it) == null }.forEach {
                add(ArgProblem(it, "unknown_argument", spec.args.map { arg -> arg.name }))
            }
            spec.args.forEach { arg ->
                val value = call.args[arg.name]
                when {
                    value == null && arg.required -> add(ArgProblem(arg.name, "missing"))
                    value != null -> addAll(check(arg, value))
                }
            }
        }
        return if (problems.isEmpty()) {
            Validation.Valid(ValidCall(spec, call))
        } else {
            Validation.Invalid(InvalidCall(spec.name, problems))
        }
    }

    private fun check(arg: ArgSpec, value: JsonElement): List<ArgProblem> = when (arg.type) {
        ArgType.ENUM -> if (arg.enum == ToolEnum.RANGE && value is JsonObject) {
            rangeObject(arg.name, value)
        } else {
            enumValue(arg.name, value, checkNotNull(arg.enum))
        }

        ArgType.INTEGER -> integer(arg, value)

        ArgType.INSTRUMENT -> id(arg.name, value, instruments, "unknown_instrument")

        ArgType.GOAL -> id(arg.name, value, goals, "unknown_goal")

        ArgType.CURRENCY -> currency(arg.name, value)

        ArgType.FILTER -> filter(arg.name, value)
    }

    private fun enumValue(name: String, value: JsonElement, enum: ToolEnum): List<ArgProblem> {
        val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
        return if (text in enum.values) emptyList() else listOf(ArgProblem(name, "not_allowed", enum.values))
    }

    /** A range written as an object (#270): one of [RangeWire.SHAPES], with values in range. */
    private fun rangeObject(name: String, value: JsonObject): List<ArgProblem> =
        if (RangeWire.parse(value) != null) emptyList() else listOf(ArgProblem(name, "not_a_range", RangeWire.SHAPES))

    private fun integer(arg: ArgSpec, value: JsonElement): List<ArgProblem> {
        val number = (value as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
            ?: return listOf(ArgProblem(arg.name, "not_an_integer"))
        return when {
            arg.minimum != null && number < arg.minimum -> listOf(ArgProblem(arg.name, "below_${arg.minimum}"))
            arg.maximum != null && number > arg.maximum -> listOf(ArgProblem(arg.name, "above_${arg.maximum}"))
            else -> emptyList()
        }
    }

    private fun id(name: String, value: JsonElement, known: Set<String>, problem: String): List<ArgProblem> {
        val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
        return if (text != null && text in known) emptyList() else listOf(ArgProblem(name, problem, known.sorted()))
    }

    private fun currency(name: String, value: JsonElement): List<ArgProblem> {
        val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
        return if (text != null && Currency.forCode(text) != null) {
            emptyList()
        } else {
            listOf(ArgProblem(name, "not_a_currency_code"))
        }
    }

    private fun filter(name: String, value: JsonElement): List<ArgProblem> {
        if (value !is JsonObject || value.isEmpty()) return listOf(ArgProblem(name, "empty_filter"))
        return value.flatMap { (key, items) ->
            val where = "$name.$key"
            val filterKey = FilterKey.fromWire(key)
                ?: return@flatMap listOf(ArgProblem(where, "unknown_key", FilterKey.entries.map { it.wire }))
            val strings = (items as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            if (strings.isNullOrEmpty() || strings.any { it == null }) {
                return@flatMap listOf(ArgProblem(where, "not_a_list_of_strings"))
            }
            filterValues(where, filterKey, strings.filterNotNull())
        }
    }

    private fun filterValues(where: String, key: FilterKey, values: List<String>): List<ArgProblem> {
        val allowed: Collection<String>? = when (key) {
            FilterKey.CATEGORIES -> categories
            FilterKey.CHANNELS -> checkNotNull(key.enum).values
            FilterKey.INSTRUMENTS -> instruments
            FilterKey.MERCHANTS -> null
            FilterKey.CURRENCIES -> null
        }
        return when {
            key == FilterKey.CURRENCIES && values.any { Currency.forCode(it) == null } ->
                listOf(ArgProblem(where, "not_a_currency_code"))

            allowed != null && values.any { it !in allowed } ->
                listOf(ArgProblem(where, "not_allowed", allowed.sorted()))

            else -> emptyList()
        }
    }
}
