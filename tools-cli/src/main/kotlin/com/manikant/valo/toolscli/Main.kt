package com.manikant.valo.toolscli

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.PrintStream

/**
 * `tools-cli`: one JSON request per line on stdin, one JSON response per line on stdout, in
 * order, flushed after each, so a runner can keep one process for a whole eval run.
 *
 * Every response carries the request's `id` (if it had one) and `ok`. A failed request answers
 * `{"ok": false, "error": …}` and the process reads on; only end of input stops it.
 */
fun main() {
    serve(System.`in`.bufferedReader(Charsets.UTF_8), PrintStream(System.out, false, Charsets.UTF_8))
}

internal fun serve(input: BufferedReader, output: PrintStream, ops: Ops = Ops()) {
    input.lineSequence().filter { it.isNotBlank() }.forEach { line ->
        output.println(respond(line, ops).toString())
        output.flush()
    }
}

internal fun respond(line: String, ops: Ops): JsonObject {
    val request = runCatching { JSON.parseToJsonElement(line).jsonObject }.getOrElse { e ->
        if (e !is SerializationException && e !is IllegalArgumentException) throw e
        return failure(null, "not a JSON object: ${e.message}")
    }
    val id = request["id"]
    return try {
        val result = runBlocking { ops.run(request) }
        buildJsonObject {
            id?.let { put("id", it) }
            put("ok", true)
            result.forEach { (key, value) -> put(key, value) }
        }
    } catch (e: BadRequest) {
        failure(id, e.message ?: "bad request")
    }
}

private fun failure(id: JsonElement?, message: String) = buildJsonObject {
    id?.let { put("id", it) }
    put("ok", false)
    put("error", message)
}

private val JSON = Json { isLenient = false }
