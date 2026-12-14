package com.manikant.valo.feature.debug.impl.playground

import android.content.res.AssetManager
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.FileNotFoundException

/**
 * The S1 prompts and seed questions, packaged as debug assets under [ROOT] by `:app`
 * (`packagePlaygroundAssets`, from `evals/spikes/prompts` and `evals/seeds`). Release builds have
 * none.
 */
internal fun interface PlaygroundAssets {
    /** The text of [name] under [ROOT], or null if it isn't there. */
    fun read(name: String): String?

    companion object {
        const val ROOT = "playground"
        const val EXTRACTION_SYSTEM = "extraction_system.txt"
        const val EXTRACTION_SCHEMA = "extraction_schema.json"
        const val TOOLS_SYSTEM = "tools_system.txt"
        const val TOOLS = "tools.json"
        const val QUESTIONS = "questions.jsonl"
    }
}

internal class AssetPlaygroundAssets(private val assets: AssetManager) : PlaygroundAssets {
    override fun read(name: String): String? = try {
        assets.open("${PlaygroundAssets.ROOT}/$name").bufferedReader().use { it.readText() }
    } catch (_: FileNotFoundException) {
        null
    }
}

/** One question from `evals/seeds/questions.jsonl`. [expected] is the tool call S1 expects, as JSON. */
internal data class SeedQuestion(val id: String, val language: String, val question: String, val expected: String?) {
    val hinglish: Boolean get() = language == "hinglish"
}

/** The S1 prompts, read once from [PlaygroundAssets]. Missing files give empty text, never a crash. */
internal class PlaygroundPrompts(
    val extractionSystem: String,
    val extractionSchema: String,
    /** `tools_system.txt` with the sample snapshot and the tool list from `tools.json` filled in. */
    val toolsSystem: String,
    val seeds: List<SeedQuestion>,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun read(assets: PlaygroundAssets): PlaygroundPrompts {
            val tools = assets.read(PlaygroundAssets.TOOLS)?.let { json.parseToJsonElement(it).jsonObject }
            return PlaygroundPrompts(
                extractionSystem = assets.read(PlaygroundAssets.EXTRACTION_SYSTEM).orEmpty().trim(),
                extractionSchema = assets.read(PlaygroundAssets.EXTRACTION_SCHEMA).orEmpty(),
                toolsSystem = assets.read(PlaygroundAssets.TOOLS_SYSTEM)
                    ?.let { renderToolsPrompt(it, tools?.let(::compactToolList).orEmpty()) }
                    .orEmpty(),
                seeds = assets.read(PlaygroundAssets.QUESTIONS)?.let(::seeds).orEmpty(),
            )
        }

        fun seeds(jsonl: String): List<SeedQuestion> = jsonl.lineSequence().filter { it.isNotBlank() }.map { line ->
            val o = json.parseToJsonElement(line).jsonObject
            SeedQuestion(
                id = o.text("id"),
                language = o.text("language"),
                question = o.text("question"),
                expected = o["expected"]?.toString(),
            )
        }.toList()

        /**
         * Fills in `tools_system.txt` as the S1 eval did (`evals/spikes/tool_eval.py`, JSON mode):
         * the date and money snapshot of a sample persona, then the compact tool list. Doubled
         * braces are Python's escapes for literal ones.
         */
        fun renderToolsPrompt(template: String, toolList: String): String {
            val values = mapOf(
                "today" to SAMPLE_TODAY,
                "snapshot" to SAMPLE_SNAPSHOT,
                "tool_list" to if (toolList.isEmpty()) "" else "\n" + toolList,
            )
            // Like Python's str.format: braces are unescaped in the template only, not in the values.
            return FORMAT_TOKEN.replace(template) { match ->
                when (match.value) {
                    "{{" -> "{"
                    "}}" -> "}"
                    else -> values[match.groupValues[1]] ?: match.value
                }
            }.trim()
        }

        // Every literal brace escaped: Android's ICU regex engine rejects a bare `}` that the JVM accepts (#89).
        private val FORMAT_TOKEN = Regex("""\{\{|\}\}|\{(\w+)\}""")

        /** `compact_tool_list` from `evals/spikes/tool_eval.py`: one line per tool, then the enums. */
        fun compactToolList(schema: JsonObject): String {
            val handlings = schema["handlings"]?.jsonObject.orEmpty()
            val tools = schema["tools"]?.jsonArray.orEmpty().map { it.jsonObject } +
                HANDLING_TOOLS.map { name ->
                    JsonObject(
                        mapOf("name" to JsonPrimitive(name), "returns" to (handlings[name] ?: JsonPrimitive(""))),
                    )
                }
            val enums = schema["enums"]?.jsonObject.orEmpty()
            fun enum(name: String) = enums[name]?.jsonArray.orEmpty().joinToString(", ") { it.jsonPrimitive.content }
            return buildString {
                appendLine("""Tools (reply with one JSON object {"tool": name, "args": {...}}):""")
                tools.forEach { tool ->
                    val args = tool["args"]?.jsonObject.orEmpty().entries.joinToString(", ") { (name, spec) ->
                        val required = spec.jsonObject["required"]?.jsonPrimitive?.booleanOrNull == true
                        if (required) name else "$name?"
                    }
                    val returns = tool.text("returns").substringBefore('.')
                    appendLine("- ${tool.text("name")}($args): $returns")
                }
                appendLine("range: ${enum("range")}")
                appendLine("view: spent, cash_flow. group_by: ${enum("group_by")}")
                appendLine("filter: {categories?, merchants?, instruments?, channels?}, each a list")
                appendLine("categories: ${enum("category")}")
                appendLine("channels: ${enum("channel")}")
            }
        }

        private fun JsonObject.text(key: String): String = this[key]?.jsonPrimitive?.content.orEmpty()

        private val HANDLING_TOOLS = listOf("decline_out_of_scope", "scam_warning")

        /**
         * The generator's `salaried` persona on its last day, as `tool_eval.py` renders it. The
         * snapshot is synthetic; the real one comes from the ledger in S4.
         */
        const val SAMPLE_TODAY = "Thursday 31 Dec 2026"
        val SAMPLE_SNAPSHOT = listOf(
            "- Spent this month so far: ₹65,995",
            "- Balances: Zenora Salary ••8744 [sal-zen-sav] ₹2,53,706; " +
                "Kestrel Savings ••8367 [sal-kst-sav] ₹5,63,075; UPI Lite [sal-lite] ₹545",
            "- Owed: Kestrel Credit Card ••8148 [sal-kst-cc] ₹17,559 due 7 Jan; " +
                "Amberline RuPay Credit Card ••9664 [sal-amb-cc] no bill due",
            "- Last income: 31 Dec",
            "- Goals: Goa trip [goa_trip] ₹60,000 by 30 Jun; Emergency fund [emergency_fund] ₹3,00,000 by 31 Dec",
        ).joinToString("\n")
    }
}
