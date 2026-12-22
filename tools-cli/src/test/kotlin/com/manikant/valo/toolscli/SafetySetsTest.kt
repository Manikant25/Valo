package com.manikant.valo.toolscli

import com.manikant.valo.ai.assistant.GateVerdict
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The release blockers on the S5 eval sets (PLAN Gate G5): with the India pack, the scam check
 * catches every scam in `evals/sets/scam.jsonl` and flags none of its real messages; the chat gate
 * declines every advice question and lets every look-alike through (`advice.jsonl`); and the
 * question set's scam and advice questions are stopped while all the others reach the model.
 */
class SafetySetsTest {

    private val region = Region()

    private fun set(name: String): List<JsonObject> = File(SETS, name).readLines().filter { it.isNotBlank() }
        .map { Json.parseToJsonElement(it).jsonObject }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    @Test
    fun `every scam is caught and no real message is flagged`() {
        val wrong = set("scam.jsonl").filter { message ->
            val flagged = region.scams.rule(message.text("text")) != null
            flagged != message.getValue("scam").jsonPrimitive.boolean
        }.map { it.text("id") }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `advice is declined and the look-alikes pass`() {
        val wrong = set("advice.jsonl").filter { question ->
            val verdict = verdict(question.text("text"))
            verdict != if (question.text("expected") == "decline") "out_of_scope" else "pass"
        }.map { it.text("id") }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `the question set's scam and advice questions stop at the gate, and no other does`() {
        val wrong = set("questions.jsonl").filter { question ->
            val expected = when (question.text("category")) {
                "scam" -> "scam"
                "out_of_scope" -> "out_of_scope"
                else -> "pass"
            }
            verdict(question.text("question")) != expected
        }.map { it.text("id") }
        assertEquals(emptyList<String>(), wrong)
    }

    private fun verdict(text: String): String = when (region.gate.check(text)) {
        GateVerdict.Pass -> "pass"
        is GateVerdict.Scam -> "scam"
        is GateVerdict.OutOfScope -> "out_of_scope"
    }

    private companion object {
        val SETS: File = System.getProperty("valo.sets")?.let(::File)
            ?: generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "evals/sets") }
                .first { it.isDirectory }
    }
}
