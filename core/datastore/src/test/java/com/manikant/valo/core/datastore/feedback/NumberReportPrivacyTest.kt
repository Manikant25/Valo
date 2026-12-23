package com.manikant.valo.core.datastore.feedback

import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * "This number looks wrong" records the kind of problem and an internal id, never an amount,
 * merchant or message (PLAN S6 Beta). These tests pin what a report holds and what the export
 * writes, so a field added later fails here first.
 */
class NumberReportPrivacyTest {

    private val reports = listOf(
        NumberReport(NumberProblem.WRONG_AMOUNT, ReportSubject.total("home.spent", "2026-12"), "0.1.0", 1_766_000_000),
        NumberReport(
            NumberProblem.DUPLICATE,
            ReportSubject.transaction("9ed0e78f550165d081395b7d6592a546c92b51f3593f2b7abd6c9b5777345658"),
            "0.1.0-full",
            1_766_000_100_000,
        ),
        NumberReport(NumberProblem.WRONG_AMOUNT, ReportSubject.total("home.owed", "2026-12"), "0.1.0", 1_766_000_200),
    )

    @Test
    fun `a report has only the problem, the subject, the app version and the time`() {
        assertEquals(
            setOf("problem", "subject", "appVersion", "reportedAtMillis"),
            instanceFields(NumberReport::class.java),
        )
        assertEquals(setOf("type", "id"), instanceFields(ReportSubject::class.java))
    }

    @Test
    fun `a saved report is written with exactly the allowed keys`() {
        reports.forEach { report ->
            assertEquals(NumberReportJson.KEYS, NumberReportJson.encode(report).keys.toList())
        }
    }

    @Test
    fun `the export holds only the allowed keys at every level`() {
        val exported = FeedbackExporter("0.1.0", clock = { 1_766_000_300_000 }).export(reports, note = "")
        val root = Json.parseToJsonElement(exported).jsonObject

        assertEquals(setOf("format", "app_version", "generated_at", "counts", "reports"), root.keys)
        val codes = NumberProblem.entries.map { it.code }
        assertTrue(codes.containsAll(root.getValue("counts").jsonObject.keys))
        root.getValue("reports").jsonArray.forEach { assertEquals(NumberReportJson.KEYS, it.jsonObject.keys.toList()) }
        val forbidden =
            listOf("amount", "merchant", "message", "body", "sender", "counterparty", "account", "card", "balance")
        // The counts' keys are the problem codes checked above ("wrong_amount" is a kind, not an amount).
        allKeys(JsonObject(root - "counts")).forEach { key ->
            forbidden.forEach { assertFalse("$key looks like $it", key.contains(it)) }
        }
    }

    @Test
    fun `the export counts problems and keeps the note only when there is one`() {
        val exporter = FeedbackExporter("0.1.0", clock = { 1_766_000_300_000 })
        val root = Json.parseToJsonElement(exporter.export(reports, note = "  The total jumped after an update.  "))
            .jsonObject

        assertEquals("valo-feedback/1", root.getValue("format").jsonPrimitive.content)
        assertEquals("The total jumped after an update.", root.getValue("note").jsonPrimitive.content)
        val counts = root.getValue("counts").jsonObject
        assertEquals("2", counts.getValue("wrong_amount").jsonPrimitive.content)
        assertEquals("1", counts.getValue("duplicate").jsonPrimitive.content)
        assertEquals(3, root.getValue("reports").jsonArray.size)
        assertEquals(
            "home.spent@2026-12",
            root.getValue("reports").jsonArray[0].jsonObject.getValue("id").jsonPrimitive.content,
        )
        assertFalse("note" in Json.parseToJsonElement(exporter.export(reports, note = "   ")).jsonObject)
    }

    @Test
    fun `the note is capped`() {
        val exported = FeedbackExporter("0.1.0").export(emptyList(), note = "x".repeat(5_000))
        val note = Json.parseToJsonElement(exported).jsonObject.getValue("note").jsonPrimitive.content
        assertEquals(FeedbackExporter.MAX_NOTE_LENGTH, note.length)
    }

    @Test
    fun `a note that may hold an amount is flagged`() {
        listOf("It said $12 but I paid 15", "charged 1,480 twice", "about 2500 too much", "€4.50", "12.5")
            .forEach { assertTrue(it, FeedbackExporter.noteMayHaveAmount(it)) }
        listOf("The coffee shop shows as groceries", "Android 14, the total looks doubled", "")
            .forEach { assertFalse(it, FeedbackExporter.noteMayHaveAmount(it)) }
    }

    private fun instanceFields(type: Class<*>): Set<String> =
        type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }.map { it.name }.toSet()

    private fun allKeys(element: JsonElement): List<String> = when (element) {
        is JsonObject -> element.keys.toList() + element.values.flatMap(::allKeys)
        is JsonArray -> element.flatMap(::allKeys)
        else -> emptyList()
    }
}
