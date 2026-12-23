package com.manikant.valo.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The network security config that ships: no cleartext anywhere, system CAs only (no user-added
 * certificates that could read the model download), and no per-domain or debug exceptions. The
 * merged release manifests and the hosts in release dex files are checked by `checkNetworkAccess`.
 */
class NetworkSecurityConfigTest {

    private val config = parseXml(appSource("res/xml/network_security_config.xml").readText())

    @Test
    fun theManifestUsesTheConfigAndNeverAllowsCleartext() {
        val application = parseXml(appSource("AndroidManifest.xml").readText()).children("application").single()
        assertEquals("@xml/network_security_config", application.getAttributeNS(ANDROID_NS, "networkSecurityConfig"))
        assertTrue(application.getAttributeNS(ANDROID_NS, "usesCleartextTraffic") != "true")
    }

    @Test
    fun cleartextIsOffAndOnlySystemCertificatesAreTrusted() {
        assertEquals("network-security-config", config.tagName)
        assertEquals(listOf("base-config"), config.children().map { it.tagName })
        val base = config.children("base-config").single()
        assertEquals("false", base.getAttribute("cleartextTrafficPermitted"))
        val anchors = base.children("trust-anchors").single().children()
        assertEquals(listOf("certificates" to "system"), anchors.map { it.tagName to it.getAttribute("src") })
    }
}
