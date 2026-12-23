package com.manikant.valo.buildlogic.networkcheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkAccessRulesTest {

    private fun manifest(application: String = CLEAN_APPLICATION, permissions: String = "") = """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.example">
            <uses-permission android:name="android.permission.INTERNET" />
            <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
            $permissions
            $application
        </manifest>
    """.trimIndent()

    private fun dex(vararg strings: String) = mapOf("classes.dex" to strings.joinToString("\u0000").toByteArray())

    @Test
    fun aCleanManifestPasses() {
        assertEquals(emptyList<String>(), NetworkAccessRules.checkManifest(manifest()))
    }

    @Test
    fun cleartextAndAMissingSecurityConfigAreCaught() {
        val problems = NetworkAccessRules.checkManifest(
            manifest(application = """<application android:usesCleartextTraffic="true" />"""),
        )
        assertEquals(2, problems.size)
        assertTrue(problems.any { "usesCleartextTraffic" in it })
        assertTrue(problems.any { "networkSecurityConfig" in it })
    }

    @Test
    fun permissionsTheSpecNeverAsksForAreCaught() {
        val problems = NetworkAccessRules.checkManifest(
            manifest(
                permissions = """
                    <uses-permission android:name="android.permission.READ_CONTACTS" />
                    <uses-permission-sdk-23 android:name="android.permission.ACCESS_FINE_LOCATION" />
                    <uses-permission android:name="com.google.android.gms.permission.AD_ID" />
                """,
            ),
        )
        assertEquals(3, problems.size)
    }

    @Test
    fun theDownloadHostItsCdnAndTextOnlyUrlsPass() {
        val clean = dex(
            "https://huggingface.co/litert-community/model/resolve/0123abcd/model.litertlm",
            "https://us.aws.cdn.hf.co",
            "http://schemas.android.com/apk/res/android",
            "See https://issuetracker.google.com/issues/1 for details",
            "https://",
        )
        assertEquals(emptyList<String>(), NetworkAccessRules.checkDex(clean))
    }

    @Test
    fun anyOtherHostIsCaught() {
        val problems = NetworkAccessRules.checkDex(
            dex("https://api.example.com/v1/collect", "https://huggingface.co.example.net/x", "wss://x"),
        )
        assertEquals(2, problems.size)
        assertTrue(problems.any { "api.example.com" in it })
        assertTrue(problems.any { "huggingface.co.example.net" in it })
    }

    @Test
    fun cleartextToTheDownloadHostIsCaught() {
        val problems = NetworkAccessRules.checkDex(dex("http://huggingface.co/model"))
        assertEquals(1, problems.size)
        assertTrue(problems.single().contains("HTTPS only"))
    }

    @Test
    fun aLookalikeOfTheCdnIsNotAllowed() {
        assertEquals(1, NetworkAccessRules.checkDex(dex("https://evilhf.co/x")).size)
    }

    private companion object {
        const val CLEAN_APPLICATION =
            """<application android:networkSecurityConfig="@xml/network_security_config" />"""
    }
}
