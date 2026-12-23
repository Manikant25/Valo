package com.manikant.valo.toolscli

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/** `extract` with `model`: the templates first, the extractor on a stand-in llama-server for what they leave. */
class ServerExtractorTest {

    private val sent = mutableListOf<JsonObject>()
    private var answer = ANSWER
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/v1/chat/completions") { exchange ->
            sent += Json.parseToJsonElement(exchange.requestBody.readBytes().decodeToString()).jsonObject
            val reply = """{"choices":[{"message":{"content":${JsonPrimitive(answer)}}}],""" +
                """"timings":{"prompt_n":80,"predicted_n":40,"prompt_ms":30.0}}"""
            val bytes = reply.encodeToByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val ops = Ops(llmUrl = "http://127.0.0.1:${server.address.port}")

    @After
    fun stop() = server.stop(0)

    private fun extract(text: String, model: Boolean = true): JsonObject = respond(
        """{"op": "extract", "sender": "TX-TIDEBK-T", "received_at": "2026-02-10T22:48:00+05:30",""" +
            """ "text": ${JsonPrimitive(text)}, "model": $model}""",
        ops,
    )

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    @Test
    fun `a message no template reads goes to the model, and its answer is validated into the ledger`() {
        val response = extract(UNKNOWN)
        assertEquals("accepted", response.text("result"))
        assertTrue(response.getValue("model_asked").jsonPrimitive.boolean)
        val extraction = response.getValue("extraction").jsonObject
        assertEquals("LLM", extraction.text("parsed_by"))
        assertEquals("34700", extraction.getValue("amount").jsonObject.text("minor"))

        val request = sent.single()
        val messages = request.getValue("messages").jsonArray.map { it.jsonObject }
        assertTrue(messages.first().text("content").startsWith("You read one"))
        assertTrue(messages.last().text("content").endsWith(UNKNOWN))
        assertEquals("json_schema", request.getValue("response_format").jsonObject.text("type"))
    }

    @Test
    fun `without model, or when a template reads it, the model isn't asked`() {
        assertEquals("needs_review", extract(UNKNOWN, model = false).text("result"))
        val known = extract(
            "Rs.292.00 debited from Zenora Bank A/c XX8744 on 20-03-26 to VPA tiffintrail.pay@zenora. " +
                "UPI Ref No 607913128383. Avl Bal Rs.46536.97. Not you? Call 1800-555-0101",
        )
        assertFalse(known.getValue("model_asked").jsonPrimitive.boolean)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `an answer that isn't the schema's JSON leaves the message in review`() {
        answer = "no idea"
        val response = extract(UNKNOWN)
        assertEquals("needs_review", response.text("result"))
        assertTrue(response.getValue("reasons").jsonArray.any { it.jsonPrimitive.content == "MODEL_NO_ANSWER" })
    }

    private companion object {
        const val UNKNOWN = "Tidewell Bank Acct XX2158 debited for Rs 347.00 on 10-Feb-26; BHOOKH EXPRESS credited. " +
            "UPI:604122067639. Call 1800-555-0104 for dispute."
        const val ANSWER = """{"is_txn": true, "kind": "PURCHASE", "amount": "347.00", "direction": "DEBIT",""" +
            """ "account_last4": "2158", "merchant": "BHOOKH EXPRESS", "ref_no": "604122067639", "balance": null,""" +
            """ "date": "10-Feb-26"}"""
    }
}
