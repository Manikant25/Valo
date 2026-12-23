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

    @Test
    fun theDexReaderListsMethodReferences() {
        val dex = testDex("Lcom/example/Home;->show", "Landroid/util/Log;->w")
        assertEquals(listOf("Lcom/example/Home;->show", "Landroid/util/Log;->w"), DexMethodRefs.read(dex))
    }

    @Test
    fun logCallsLeftInAReleaseDexAreCaught() {
        val dex = testDex(
            "Landroid/util/Log;->w",
            "Landroid/util/Log;->e",
            "Ljava/lang/Throwable;->printStackTrace",
            "Landroid/util/Log;->getStackTraceString",
            "Lcom/example/Logger;->w",
        )
        val problems = ReleaseContentRules.check(cleanEntries, mapOf("classes.dex" to dex))
        assertEquals(3, problems.size)
        assertTrue(problems.all { "release builds must not log" in it })
    }

    @Test
    fun aDexWithoutLogCallsPasses() {
        val dex = testDex("Lcom/example/Home;->show", "Landroid/os/Trace;->beginSection")
        assertTrue(ReleaseContentRules.check(cleanEntries, mapOf("classes.dex" to dex)).isEmpty())
    }
}
