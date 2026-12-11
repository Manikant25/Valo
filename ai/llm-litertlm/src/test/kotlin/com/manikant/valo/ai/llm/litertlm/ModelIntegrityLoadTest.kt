package com.manikant.valo.ai.llm.litertlm

import com.manikant.valo.ai.llm.InMemoryVerifiedModelStore
import com.manikant.valo.ai.llm.ModelIntegrity
import com.manikant.valo.ai.llm.ModelIntegrityException
import com.manikant.valo.ai.llm.VerifiedModelFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

/** [LiteRtLlmConfig.modelIntegrity]: the model file is checked before any native call. */
class ModelIntegrityLoadTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val content = "not really a model, but the right one".toByteArray()
    private val expected = ModelIntegrity(sha256 = sha256(content), sizeBytes = content.size.toLong())
    private val factory = FakeNativeEngineFactory()
    private val backendStore = InMemoryBackendStore()
    private val verified = InMemoryVerifiedModelStore()

    private fun engine(config: LiteRtLlmConfig) =
        LiteRtLlmEngine(config, backendStore, Dispatchers.IO, factory, verified)

    private fun model(bytes: ByteArray = content): File = folder.newFile("gemma.litertlm").apply { writeBytes(bytes) }

    @Test
    fun `a file that doesn't match fails before any native call, and no backend is blamed`() {
        val file = model("random bytes of the same length as the real one!".toByteArray().copyOf(content.size))
        val engine = engine(LiteRtLlmConfig(modelPath = file.absolutePath, modelIntegrity = expected))

        val error = assertThrows(ModelIntegrityException::class.java) { runBlocking { engine.load() } }

        assertEquals(file.absolutePath, error.path)
        assertTrue(factory.engines.isEmpty())
        assertTrue(factory.log.snapshot().isEmpty())
        assertNull(backendStore.read(file.name))
        assertTrue(!engine.isLoaded)
    }

    @Test
    fun `a matching file loads, and a warm load uses the remembered result`() = runTest {
        val file = model()
        val engine = engine(LiteRtLlmConfig(modelPath = file.absolutePath, modelIntegrity = expected))
        engine.load()
        assertEquals(sha256(content), verified.read(file.absolutePath)?.sha256)
        engine.unload()

        // Unchanged size and modification time: not hashed again, so even changed bytes load.
        val stamp = file.lastModified()
        file.writeBytes(content.reversedArray())
        file.setLastModified(stamp)
        engine.load()
        assertTrue(engine.isLoaded)
        engine.unload()
    }

    @Test
    fun `a stale remembered result doesn't hide a replaced file`() {
        val file = model(content.reversedArray())
        verified.write(
            VerifiedModelFile(file.absolutePath, content.size.toLong(), file.lastModified() - 5_000, expected.sha256),
        )
        val engine = engine(LiteRtLlmConfig(modelPath = file.absolutePath, modelIntegrity = expected))

        assertThrows(ModelIntegrityException::class.java) { runBlocking { engine.load() } }
        assertNull(verified.read(file.absolutePath))
    }

    @Test
    fun `files given per backend are not checked`() = runTest {
        val file = model("wrong".toByteArray())
        val engine = engine(
            LiteRtLlmConfig(
                modelPath = file.absolutePath,
                backends = listOf(LiteRtBackend.Gpu),
                modelPaths = mapOf(LiteRtBackend.Gpu to folder.newFile("other.litertlm").absolutePath),
                modelIntegrity = expected,
            ),
        )

        engine.load()

        assertTrue(engine.isLoaded)
        engine.unload()
    }

    @Test
    fun `a missing file is left to the fallback`() = runTest {
        val missing = File(folder.root, "missing.litertlm")
        val engine = engine(LiteRtLlmConfig(modelPath = missing.absolutePath, modelIntegrity = expected))

        // The fake runtime doesn't read the file; the real one reports it as ModelMissing.
        engine.load()

        assertTrue(engine.isLoaded)
        engine.unload()
    }

    @Test
    fun `the preferences store round-trips a verified file`() {
        val preferences = FakeSharedPreferences()
        val store = SharedPreferencesVerifiedModelStore(preferences)
        val file = VerifiedModelFile("/models/gemma.litertlm", 2_588_147_712, 1_765_000_000_000, "a".repeat(64))

        assertNull(store.read(file.path))
        store.write(file)
        assertEquals(file, SharedPreferencesVerifiedModelStore(preferences).read(file.path))

        store.clear(file.path)
        assertNull(store.read(file.path))
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
