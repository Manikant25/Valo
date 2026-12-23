package com.manikant.valo.buildlogic.releasecheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseContentRulesTest {

    private val cleanEntries = listOf(
        "AndroidManifest.xml",
        "classes.dex",
        "assets/dexopt/baseline.prof",
        "lib/arm64-v8a/libsqlcipher.so",
        "res/raw/fonts.ttf",
    )

    @Test
    fun aCleanReleaseApkPasses() {
        val dex = mapOf("classes.dex" to "Lcom/manikant/valo/feature/home/impl/HomeScreen;".toByteArray())
        assertTrue(ReleaseContentRules.check(cleanEntries, dex).isEmpty())
    }

    @Test
    fun debugAssetsAreCaught() {
        val entries = cleanEntries + "assets/playground/questions.jsonl" + "assets/fixtures/v1/salaried/ledger.json"
        assertEquals(2, ReleaseContentRules.check(entries, emptyMap()).size)
    }

    @Test
    fun theLlmRuntimeShipsInRelease() {
        // #46: release builds load the downloaded model, so LiteRT-LM's library and classes are allowed.
        val entries = cleanEntries + "lib/arm64-v8a/liblitertlm_jni.so"
        val dex = mapOf(
            "classes.dex" to "Lcom/google/ai/edge/litertlm/Engine;".toByteArray(),
            "classes2.dex" to "Lcom/manikant/valo/ai/llm/litertlm/LiteRtLlmEngine;".toByteArray(),
        )
        assertTrue(ReleaseContentRules.check(entries, dex).isEmpty())
    }

    @Test
    fun debugOnlyCodeInTheDexIsCaught() {
        val playground = "Lcom/manikant/valo/feature/debug/impl/playground/ChatViewModel;".toByteArray()
        val runtime = "Lcom/manikant/valo/debug/LiteRtPlaygroundRuntime;".toByteArray()
        val problems = ReleaseContentRules.check(
            cleanEntries,
            mapOf("classes.dex" to playground, "classes2.dex" to runtime),
        )
        assertEquals(2, problems.size)
    }
}
