package com.manikant.valo.ai.modelstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL

class ModelCatalogTest {

    @Test
    fun everyEntryIsPinnedToAHuggingFaceCommitOnTheDownloadHost() {
        ModelCatalog.entries.forEach { model ->
            val url = URL(model.url)
            assertTrue(model.id, ModelHosts.isAllowed(url))
            assertEquals(ModelHosts.DOWNLOAD_HOST, url.host)
            assertEquals("/${model.repo}/resolve/${model.commit}/${model.fileName}", url.path)
            assertEquals(null, url.query)
        }
    }

    @Test
    fun idsAndFileNamesAreUnique() {
        assertEquals(ModelCatalog.entries.size, ModelCatalog.entries.map { it.id }.toSet().size)
        assertEquals(ModelCatalog.entries.size, ModelCatalog.entries.map { it.fileName }.toSet().size)
    }

    @Test
    fun everyEntryHasAnAllowedLicenceAndItsNotice() {
        ModelCatalog.entries.forEach { model ->
            // Models under the Gemma Terms of Use were ruled out (#11): permissive licences only.
            assertTrue(model.id, model.licence.spdxId in ALLOWED_LICENCES)
            assertTrue(model.id, model.licence.notice.isNotBlank())
            assertTrue(model.id, model.licence.url.startsWith("https://"))
        }
    }

    @Test
    fun theBrainIsTheShippedGemmaFile() {
        val brain = ModelCatalog.brain
        assertEquals(ModelPurpose.ChatAndExtraction, brain.purpose)
        assertEquals("gemma-4-E2B-it.litertlm", brain.fileName)
        assertEquals(2_588_147_712, brain.integrity.sizeBytes)
        assertEquals("181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c", brain.integrity.sha256)
        assertEquals(
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/" +
                "0cf3bf1bda4b23e529296ca85ea8ba97807e027c/gemma-4-E2B-it.litertlm",
            brain.url,
        )
        assertEquals(brain, ModelCatalog.byId(brain.id))
    }

    @Test
    fun theFold4GetsTheBrainAndA4GbPhoneIsLite() {
        val brain = ModelCatalog.brain
        assertEquals(DeviceTier.Supported, DeviceGate.tier(brain, DeviceMemory(totalBytes = 11_200_000_000), ARM64))
        assertEquals(DeviceTier.Unsupported, DeviceGate.tier(brain, DeviceMemory(totalBytes = 3_600_000_000), ARM64))
    }

    private companion object {
        val ARM64 = listOf("arm64-v8a")
        val ALLOWED_LICENCES = setOf("Apache-2.0", "MIT")
    }
}
