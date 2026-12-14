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
    fun theLlmRuntimesNativeLibraryIsCaught() {
        val problems = ReleaseContentRules.check(cleanEntries + "lib/arm64-v8a/liblitertlm_jni.so", emptyMap())
        assertEquals(1, problems.size)
        assertTrue(problems.single().contains("liblitertlm_jni.so"))
    }

    @Test
    fun debugOnlyCodeInTheDexIsCaught() {
        val playground = "Lcom/manikant/valo/feature/debug/impl/playground/ChatViewModel;".toByteArray()
        val runtime = "Lcom/google/ai/edge/litertlm/Engine;".toByteArray()
        val problems = ReleaseContentRules.check(
            cleanEntries,
            mapOf("classes.dex" to playground, "classes2.dex" to runtime),
        )
        assertEquals(2, problems.size)
    }
}
