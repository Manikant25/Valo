package com.manikant.valo.domain.tools

import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.SpendChannel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ToolSchemasTest {

    @Test
    fun `the fourteen tools of PROJECT section 7 and the Kotlin-only query, each named once`() {
        val names = ToolSchemas.tools.map { it.name }
        assertEquals(15, names.size)
        assertEquals(listOf(ToolSchemas.QUERY_MONEY), ToolSchemas.tools.filter { it.hidden }.map { it.name })
        assertEquals(names.toSet().size, names.size)
        assertNotNull(ToolSchemas.tool("get_total_spend"))
    }

    @Test
    fun `the range enum is the resolver's, and every spend channel has a wire name`() {
        assertEquals(NamedRange.entries.map { it.wire }, ToolEnum.RANGE.values)
        assertEquals(SpendChannel.entries.toSet(), ToolChannel.entries.map { it.spendChannel }.toSet())
    }

    @Test
    fun `the prompt list names every tool with its optional arguments marked`() {
        val list = ToolSchemas.promptList()
        ToolSchemas.tools.forEach { assertEquals(it.name, !it.hidden, list.contains("- ${it.name}(")) }
        // The query's own values aren't read by the model either.
        assertFalse(list.contains("metric:"))
        assertTrue(list.contains("- get_total_spend(range, view, group_by?, filter?)"))
        assertTrue(list.contains("- get_owed()"))
        assertTrue(list.contains("- range: today|yesterday|"))
    }

    @Test
    fun `the prompt list says what explain_balance_change is for, and only where tools get confused`() {
        val list = ToolSchemas.promptList()
        assertTrue(
            list.contains(
                "- explain_balance_change(instrument?, range): why balance fell, where money went " +
                    "(instrument = account id)",
            ),
        )
        val hinted = ToolSchemas.tools.filter { it.hint != null && !it.hidden }.map { it.name }
        assertEquals(listOf(ToolSchemas.EXPLAIN_BALANCE_CHANGE, ToolSchemas.GET_UNEXPLAINED_OUTFLOWS), hinted)
        assertTrue(list.contains("- get_unexplained_outflows(range): untracked"))
        assertTrue(list.contains("""- filter: {"categories": ["emi_loans"]}; keys categories, merchants,"""))
    }

    @Test
    fun `the grammar has one alternative per tool, with required args and nothing extra`() {
        val alternatives = ToolSchemas.jsonSchema().getValue("anyOf").jsonArray.map { it.jsonObject }
        assertEquals(ToolSchemas.tools.count { !it.hidden }, alternatives.size)
        val spend = alternatives.first {
            it.at("properties", "tool").getValue("enum").jsonArray.single().jsonPrimitive.content == "get_total_spend"
        }
        val args = spend.at("properties", "args")
        assertEquals(listOf("range", "view"), args.getValue("required").jsonArray.map { it.jsonPrimitive.content })
        assertEquals("false", args.getValue("additionalProperties").jsonPrimitive.content)
    }

    /**
     * `evals/seeds/tools.json` is generated: the Python evals validate calls with the same schema
     * the app uses. After changing a tool, rewrite it with
     * `./gradlew :domain:tools:test -Pvalo.writeToolSeeds`.
     */
    @Test
    fun `evals seeds tools json matches ToolSchemas`() {
        val file = File(checkNotNull(System.getProperty("valo.toolSeeds")) { "valo.toolSeeds not set" })
        val current = Json.parseToJsonElement(file.readText()).jsonObject
        val generated = ToolSchemas.seedsJson()
        if (System.getProperty("valo.writeToolSeeds") == "true") {
            val merged = buildJsonObject {
                current.forEach { (key, value) -> put(key, generated[key] ?: value) }
                generated.forEach { (key, value) -> if (key !in current) put(key, value) }
            }
            file.writeText(PRETTY.encodeToString(JsonObject.serializer(), merged) + "\n")
            return
        }
        generated.forEach { (key, value) ->
            assertEquals(
                "evals/seeds/tools.json \"$key\" is out of date: " +
                    "run ./gradlew :domain:tools:test -Pvalo.writeToolSeeds",
                value,
                current[key],
            )
        }
    }

    private fun JsonObject.at(vararg path: String): JsonObject =
        path.fold(this) { node, key -> node.getValue(key).jsonObject }

    private companion object {
        val PRETTY = Json {
            prettyPrint = true
            prettyPrintIndent = "  "
        }
    }
}
