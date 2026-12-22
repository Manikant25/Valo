package com.manikant.valo.toolscli

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.SessionOptions
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/** The engine against a stand-in llama-server that records what it was sent. */
class LlamaServerEngineTest {

    private val sent = mutableListOf<JsonObject>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/v1/chat/completions") { exchange ->
            sent += Json.parseToJsonElement(exchange.requestBody.readBytes().decodeToString()).jsonObject
            val reply = """{"choices":[{"message":{"content":"reply ${sent.size}"}}],""" +
                """"timings":{"prompt_n":12,"predicted_n":3,"prompt_ms":40.5,"prompt_per_second":300.0,""" +
                """"predicted_per_second":30.0}}"""
            val bytes = reply.encodeToByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val engine = LlamaServerEngine("http://127.0.0.1:${server.address.port}")

    @After
    fun stop() = server.stop(0)

    @Test
    fun `a session sends its whole conversation, greedily, and a fork carries it on`() = runBlocking {
        engine.load()
        val parent = engine.openSession(SessionOptions(systemPrompt = "You are Valo.", constrainedOutput = true))
        val first = parent.generate("Q1", GenerationOptions(maxOutputTokens = 50, jsonSchema = """{"type":"object"}"""))
            .toList().joinToString("") { it.text }
        assertEquals("reply 1", first)
        val fork = parent.fork()
        fork.generate("Q2", GenerationOptions(maxOutputTokens = 50)).toList()

        val roles = sent[1].getValue("messages").jsonArray.map { it.jsonObject.getValue("role").jsonPrimitive.content }
        assertEquals(listOf("system", "user", "assistant", "user"), roles)
        assertEquals("0.0", sent[0].getValue("temperature").toString())
        assertEquals(
            "json_schema",
            sent[0].getValue("response_format").jsonObject.getValue("type").jsonPrimitive.content,
        )
        assertNull(sent[1]["response_format"])
        assertEquals(12, fork.lastStats()?.prefillTokens)
        assertEquals(listOf(true, false), engine.turns.map { it.constrained })
    }

    @Test
    fun `a schema on a session opened without constrained output is refused`() = runBlocking {
        engine.load()
        val session = engine.openSession(SessionOptions())
        val error = runCatching {
            session.generate("Q", GenerationOptions(maxOutputTokens = 5, jsonSchema = """{"type":"object"}""")).toList()
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertTrue(sent.isEmpty())
    }
}
