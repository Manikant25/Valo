package com.manikant.valo.ai.llm.litertlm.process

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.ModelIntegrity
import com.manikant.valo.ai.llm.Sampling
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.litertlm.BackendAttempt
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmConfig
import com.manikant.valo.ai.llm.litertlm.NoBackendLoadedException
import com.manikant.valo.ai.llm.remote.LlmReply
import com.manikant.valo.ai.llm.remote.LlmRequest
import com.manikant.valo.ai.llm.remote.RemoteError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmMessagesTest {

    private val requests = listOf(
        LlmRequest.Load(1, mapOf("modelPath" to "/models/test.litertlm", "backends" to "Gpu,Cpu")),
        LlmRequest.Unload(2),
        LlmRequest.OpenSession(3, 10, SessionOptions()),
        LlmRequest.OpenSession(
            4,
            11,
            SessionOptions(
                systemPrompt = "You read bank messages.",
                prefillSystemPrompt = true,
                constrainedOutput = true,
                sampling = Sampling(temperature = 0.7, topK = 40, topP = 0.95, seed = 7),
            ),
        ),
        LlmRequest.Fork(5, 11, 12),
        LlmRequest.Generate(6, 12, "Spent 250.00 at a store", GenerationOptions()),
        LlmRequest.Generate(7, 12, "x", GenerationOptions(maxOutputTokens = 160, jsonSchema = """{"type":"object"}""")),
        LlmRequest.TokenCount(8, 12),
        LlmRequest.CloseSession(9, 12),
        LlmRequest.Cancel(6),
    )

    private val replies = listOf(
        LlmReply.Text(6, "Hel"),
        LlmReply.Loaded(1, "GPU"),
        LlmReply.Finished(6, null),
        LlmReply.Finished(6, GenerationStats(120, 30, 210.5, 400.0, 22.5)),
        LlmReply.Count(8, 431),
        LlmReply.Done(9),
        LlmReply.Failed(7, RemoteError.SESSION_CANCELLED, "Task cancelled"),
    )

    @Test
    fun `every request survives the trip`() {
        requests.forEach { request ->
            val encoded = LlmMessages.encode(request)
            assertEquals(request, LlmMessages.decodeRequest(encoded.what, encoded.fields))
        }
    }

    @Test
    fun `every reply survives the trip`() {
        replies.forEach { reply ->
            val encoded = LlmMessages.encode(reply)
            assertEquals(reply, LlmMessages.decodeReply(encoded.what, encoded.fields))
        }
    }

    @Test
    fun `only values a Bundle holds are sent, and nulls are left out`() {
        (requests.map(LlmMessages::encode) + replies.map(LlmMessages::encode)).forEach { encoded ->
            assertTrue(
                encoded.fields.values.all {
                    it is String || it is Int || it is Long || it is Boolean ||
                        it is Double
                },
            )
        }
        val plain = LlmMessages.encode(LlmRequest.Generate(1, 2, "x", GenerationOptions()))
        assertEquals(setOf("call", "session", "prompt"), plain.fields.keys)
    }

    @Test
    fun `an error kind this side doesn't know is a runtime error`() {
        val reply = LlmMessages.decodeReply(
            LlmMessages.FAILED,
            mapOf("call" to 1L, "error" to "NEWER", "message" to "m"),
        )
        assertEquals(RemoteError.RUNTIME, (reply as LlmReply.Failed).error)
    }

    @Test
    fun `the runtime config survives the trip as load params`() {
        val config = LiteRtLlmConfig(
            modelPath = "/models/test.litertlm",
            backends = listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu),
            modelIntegrity = ModelIntegrity("a".repeat(64), 1_000),
            modelVersion = "v1",
            cacheDir = "/cache",
            cpuThreads = 4,
            collectStats = true,
            speculativeDecoding = false,
        )
        assertEquals(config, liteRtLlmConfig(config.toParams()))

        val npu = LiteRtLlmConfig(
            modelPath = "/models/test.litertlm",
            backends = listOf(LiteRtBackend.Npu, LiteRtBackend.Cpu),
            nativeLibraryDir = "/data/app/lib/arm64",
        )
        assertEquals(npu, liteRtLlmConfig(npu.toParams()))

        val plain = LiteRtLlmConfig(modelPath = "/models/test.litertlm")
        assertEquals(plain, liteRtLlmConfig(plain.toParams()))
    }

    @Test
    fun `no backend loading tells a missing file from a failed load`() {
        val missing = loadFailure(
            NoBackendLoadedException(
                listOf(
                    BackendAttempt(LiteRtBackend.Gpu, BackendAttempt.Outcome.ModelMissing),
                    BackendAttempt(LiteRtBackend.Cpu, BackendAttempt.Outcome.ModelMissing),
                ),
            ),
        )
        assertEquals(RemoteError.MODEL_MISSING, missing.error)

        val failed = loadFailure(
            NoBackendLoadedException(listOf(BackendAttempt(LiteRtBackend.Cpu, BackendAttempt.Outcome.Failed, "init"))),
        )
        assertEquals(RemoteError.LOAD_FAILED, failed.error)
        assertEquals("CPU Failed init", failed.message)
    }
}
