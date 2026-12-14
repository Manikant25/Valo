package com.manikant.valo.feature.debug.impl.playground

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The prompts as `:app` packages them, read from the repository's `evals` files. */
class PlaygroundPromptsTest {

    private val evals = File(requireNotNull(System.getProperty("valo.evals")) { "valo.evals is set by Gradle" })

    /** Where `packagePlaygroundAssets` copies each asset from. */
    private val sources = mapOf(
        PlaygroundAssets.EXTRACTION_SYSTEM to "spikes/prompts/extraction_system.txt",
        PlaygroundAssets.EXTRACTION_SCHEMA to "spikes/prompts/extraction_schema.json",
        PlaygroundAssets.TOOLS_SYSTEM to "spikes/prompts/tools_system.txt",
        PlaygroundAssets.TOOLS to "seeds/tools.json",
        PlaygroundAssets.QUESTIONS to "seeds/questions.jsonl",
    )

    private val prompts = PlaygroundPrompts.read { name -> sources[name]?.let { File(evals, it).readText() } }

    @Test
    fun `the tools prompt is filled in as the S1 eval filled it`() {
        val prompt = prompts.toolsSystem
        assertTrue(prompt.startsWith("You are Valo, a private money assistant"))
        assertTrue("Today is ${PlaygroundPrompts.SAMPLE_TODAY}." in prompt)
        assertTrue(PlaygroundPrompts.SAMPLE_SNAPSHOT in prompt)
        assertTrue("- get_total_spend(range, view, group_by?, filter?): Total, breakdown, coverage %" in prompt)
        assertTrue("- scam_warning(): " in prompt)
        assertTrue("""Call: {"tool": "get_pending_refunds", "args": {}}""" in prompt)
        val nested = """"filter": {"categories": ["groceries"]}}}"""
        assertTrue("doubled braces become single ones", nested in prompt)
        assertFalse(
            "no placeholders or escaped braces are left",
            Regex("""\{\{|\{today}|\{snapshot}|\{tool_list}""").containsMatchIn(prompt),
        )
        val header = """Tools (reply with one JSON object {"tool": name, "args": {...}}):"""
        assertTrue("braces in the filled-in values stay as they are", header in prompt)
    }

    @Test
    fun `seeds come in English and Hinglish with their expected tool calls`() {
        val seeds = prompts.seeds
        assertEquals(File(evals, "seeds/questions.jsonl").readLines().count { it.isNotBlank() }, seeds.size)
        assertTrue(seeds.any { it.hinglish } && seeds.any { !it.hinglish })
        val first = seeds.first()
        assertEquals("seed-total-1", first.id)
        assertTrue(first.expected!!.contains("get_total_spend"))
    }

    @Test
    fun `the extraction prompt and schema are the S1 ones`() {
        assertTrue(prompts.extractionSystem.startsWith("You read one Indian bank"))
        val schema = Json.parseToJsonElement(prompts.extractionSchema).jsonObject
        assertEquals(ExtractField.entries.map { it.key }.toSet(), schema["properties"]!!.jsonObject.keys)
    }

    @Test
    fun `missing assets give empty prompts`() {
        val empty = PlaygroundPrompts.read { null }
        assertEquals("", empty.toolsSystem)
        assertTrue(empty.seeds.isEmpty())
    }
}
