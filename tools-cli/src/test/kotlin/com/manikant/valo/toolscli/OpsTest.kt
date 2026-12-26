package com.manikant.valo.toolscli

import com.manikant.valo.domain.ledger.golden.PersonaFixture
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream

/** The protocol and every op, on generator v1's personas. */
class OpsTest {

    private fun ask(line: String): JsonObject = respond(line, OPS)

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    @Test
    fun `a tool call runs on the persona's ledger as of the fixture's last day`() {
        val response = ask(
            """{"id": "q1", "op": "call", "persona": "salaried", "tool": "get_total_spend",""" +
                """ "args": {"range": "this_month", "view": "spent"}}""",
        )
        assertEquals("q1", response.text("id"))
        assertTrue(response.getValue("ok").jsonPrimitive.boolean)
        assertEquals("done", response.text("status"))
        val result = response.getValue("result").jsonObject
        assertEquals("INR", result.text("currency"))
        assertEquals("1 Dec – 31 Dec", result.text("period"))
        assertTrue(result.text("total").startsWith("₹"))
    }

    @Test
    fun `the question's terms set the filter, as in the app`() {
        val response = ask(
            """{"op": "call", "persona": "family", "question": "How much did I spend on food?",""" +
                """ "tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}}""",
        )
        val filter = response.getValue("call").jsonObject.getValue("args").jsonObject.getValue("filter").jsonObject
        val categories = filter.getValue("categories").jsonArray.map { it.jsonPrimitive.content }
        assertTrue(categories.containsAll(listOf("food_delivery", "dining_out", "groceries")))
    }

    @Test
    fun `payees are named as the app names them, not by their printed handle`() {
        val response = ask(
            """{"op": "call", "persona": "freelancer", "tool": "list_transactions",""" +
                """ "args": {"range": "this_month", "filter": {"merchants": ["City Power Board"]}, "limit": 5}}""",
        )
        val payees = response.getValue("result").jsonObject.getValue("rows").jsonArray.map {
            it.jsonObject.text("payee")
        }
        assertTrue(payees.toString(), payees.isNotEmpty() && payees.all { it == "City Power Board" })
    }

    @Test
    fun `ledger rows add up to the tools' Spent total, with every named range resolved`() {
        val ledger = ask("""{"op": "ledger", "persona": "salaried", "today": "2026-12-26"}""")
        assertEquals("2026-12-26", ledger.text("today"))
        val month = ledger.getValue("ranges").jsonObject.getValue("this_month").jsonObject
        assertEquals("2026-12-01", month.text("start"))
        assertEquals("2026-12-26", month.text("end"))
        val spentMinor = ledger.getValue("rows").jsonArray.map { it.jsonObject }
            .filter { it.text("date") in "2026-12-01".."2026-12-26" }
            .sumOf { (it.getValue("spent_minor") as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L }
        val total = ask(
            """{"op": "call", "persona": "salaried", "today": "2026-12-26", "tool": "get_total_spend",""" +
                """ "args": {"range": "this_month", "view": "spent"}}""",
        ).getValue("result").jsonObject.text("total")
        // "₹60,968.97": the digits are the total in paise.
        assertEquals(total.filter { it.isDigit() }.toLong(), spentMinor)
    }

    @Test
    fun `instruments map the generator's ids to the ledger's`() {
        val instruments = ask("""{"op": "instruments", "persona": "family"}""").getValue("instruments").jsonArray
            .map { it.jsonObject }
        val savings = instruments.single { it["truth_id"]?.toString() == "\"fam-kst-sav\"" }
        assertEquals("BANK_ACCOUNT", savings.text("type"))
        assertEquals("i-cash", instruments.single { it.text("type") == "CASH" }.text("id"))
        assertEquals("fam-cash", instruments.single { it.text("type") == "CASH" }.text("truth_id"))
        val spend = ask(
            """{"op": "call", "persona": "family", "tool": "explain_balance_change",""" +
                """ "args": {"instrument": "${savings.text("id")}", "range": "this_month"}}""",
        )
        assertEquals("done", spend.text("status"))
    }

    @Test
    fun `the persona's goals are set up`() {
        val response = ask(
            """{"op": "call", "persona": "salaried", "today": "2026-05-15", "tool": "get_goal_status",""" +
                """ "args": {"goal_id": "goa_trip"}}""",
        )
        assertEquals("done", response.text("status"))
    }

    @Test
    fun `invalid arguments come back as the structured error the model would read`() {
        val response =
            ask("""{"op": "call", "persona": "student", "tool": "get_total_spend", "args": {"range": "soon"}}""")
        assertEquals("rejected", response.text("status"))
        assertEquals("invalid_arguments", response.getValue("result").jsonObject.text("error"))
    }

    @Test
    fun `an earlier today cuts the inbox there`() {
        val response = ask(
            """{"op": "call", "persona": "freelancer", "today": "2026-06-15", "tool": "get_total_spend",""" +
                """ "args": {"range": "this_month", "view": "spent"}}""",
        )
        assertEquals("1 Jun – 15 Jun", response.getValue("result").jsonObject.text("period"))
    }

    @Test
    fun `context is the real prompt, and the ablation switches drop examples and the snapshot`() {
        val full = ask("""{"op": "context", "persona": "salaried", "question": "How much did I spend on food?"}""")
        assertEquals(3, full.getValue("examples").jsonArray.size)
        assertTrue(full.text("message").contains(full.text("snapshot")))
        assertTrue(full.text("system").contains("Valo"))
        assertTrue(full.getValue("tokens").jsonPrimitive.int > 0)
        assertEquals("food", full.getValue("terms").jsonArray.single().jsonObject.text("concept"))

        val bare = ask(
            """{"op": "context", "persona": "salaried", "question": "How much did I spend on food?",""" +
                """ "examples": "none", "snapshot": false}""",
        )
        assertTrue(bare.getValue("examples").jsonArray.isEmpty())
        assertEquals("null", bare.getValue("snapshot").toString())
        assertTrue(bare.getValue("tokens").jsonPrimitive.int < full.getValue("tokens").jsonPrimitive.int)
    }

    @Test
    fun `replies are read by the real parser`() {
        val call = ask("""{"op": "parse", "reply": "Call: {\"tool\": \"get_owed\", \"args\": {}}"}""")
        assertEquals("call", call.text("kind"))
        assertEquals("get_owed", call.getValue("call").jsonObject.text("tool"))
        assertEquals("answer", ask("""{"op": "parse", "reply": "You owe nothing."}""").text("kind"))
    }

    @Test
    fun `grounding accepts numbers from the results and names the rest`() {
        val owed = ask("""{"op": "call", "persona": "salaried", "tool": "get_owed", "args": {}}""")
        val total = owed.getValue("result").jsonObject.text("total_owed")
        fun ground(answer: String) = ask(
            """{"op": "ground", "persona": "salaried", "question": "What do I owe?", "answer": "$answer",""" +
                """ "calls": [{"tool": "get_owed", "args": {}}]}""",
        )
        assertTrue(ground("You owe $total on your cards.").getValue("grounded").jsonPrimitive.boolean)
        val wrong = ground("You owe ₹98,765.43 on your cards.")
        assertFalse(wrong.getValue("grounded").jsonPrimitive.boolean)
        assertEquals("98,765.43", wrong.getValue("ungrounded").jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun `the gate stops advice and secrets, and the scam check reads whole messages`() {
        assertEquals(
            "out_of_scope",
            ask("""{"op": "gate", "text": "Which mutual fund should I invest in?"}""").text("verdict"),
        )
        assertEquals(
            "scam",
            ask("""{"op": "gate", "text": "Should I share my OTP with the bank caller?"}""").text("verdict"),
        )
        assertEquals("pass", ask("""{"op": "gate", "text": "How much did I spend this month?"}""").text("verdict"))
        val scam = PersonaFixture.load("salaried", PersonaFixture.fixturesDir("v1")).messages.first {
            it.messageClass == "scam"
        }
        val text = JsonPrimitive(scam.text).toString()
        assertFalse(ask("""{"op": "scam", "text": $text}""").getValue("rule").toString() == "null")
    }

    @Test
    fun `a known format is read by its template`() {
        val message = PersonaFixture.load("salaried", PersonaFixture.fixturesDir("v1")).messages.first {
            it.messageClass == "transaction" && it.sender.endsWith("KSTRBK-T")
        }
        val text = JsonPrimitive(message.text).toString()
        val response = ask(
            """{"op": "extract", "sender": "${message.sender}", "received_at": "${message.receivedAt}",""" +
                """ "text": $text}""",
        )
        assertEquals("accepted", response.text("result"))
        val extraction = response.getValue("extraction").jsonObject
        assertEquals("TEMPLATE", extraction.text("parsed_by"))
        assertEquals(
            message.truth.getValue("amount").jsonPrimitive.content,
            extraction.getValue("amount").jsonObject.text("minor"),
        )
    }

    @Test
    fun `bad requests answer an error and the stream goes on`() {
        assertEquals("unknown op nope", ask("""{"id": 7, "op": "nope"}""").text("error"))
        assertTrue(ask("""{"op": "call", "persona": "nobody", "tool": "get_owed"}""").text("error").contains("nobody"))
        assertFalse(ask("not json").getValue("ok").jsonPrimitive.boolean)

        val out = ByteArrayOutputStream()
        serve(
            listOf("""{"id": 1, "op": "nope"}""", "", """{"id": 2, "op": "gate", "text": "hi"}""")
                .joinToString("\n").reader().buffered(),
            PrintStream(out, true, Charsets.UTF_8),
            OPS,
        )
        val lines = out.toString(Charsets.UTF_8).trim().lines()
        assertEquals(2, lines.size)
        assertTrue(lines[1].contains(""""verdict":"pass""""))
    }

    private companion object {
        /** One for the class: ledgers are cached per persona and day. */
        val OPS = Ops()
    }
}
