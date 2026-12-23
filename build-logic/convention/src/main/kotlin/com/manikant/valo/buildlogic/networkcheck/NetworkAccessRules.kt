package com.manikant.valo.buildlogic.networkcheck

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The network audit (APP_SPEC §5, §11; PLAN S6): what a release build of Valo may reach and ask
 * for. Pure logic, so it can be unit-tested without Gradle; [CheckNetworkAccessTask] feeds it each
 * release variant's merged manifest and the dex files of its APKs.
 *
 * The dex check finds every `http://` or `https://` literal in the code that ships, the app's and
 * every library's, and allows only the hosts below. A URL put together at run time from pieces
 * would not show up, so the download host stays a single literal constant.
 */
object NetworkAccessRules {

    /**
     * Hosts Valo connects to: the model download (#46), from Hugging Face, which redirects to its
     * CDN under `hf.co`. An opted-in exchange-rate host (SG1) gets added here when it exists.
     */
    val CONTACTED_HOSTS = listOf("huggingface.co", "hf.co", "*.hf.co")

    /**
     * URLs that appear in library code as text, never fetched: XML namespaces and links in
     * error messages. Adding a host here needs the code that holds it to be read first.
     */
    val TEXT_ONLY_HOSTS = listOf(
        "schemas.android.com",
        "developer.android.com",
        "issuetracker.google.com",
        "goo.gle",
        "youtrack.jetbrains.com",
        "www.w3.org",
    )

    /** APP_SPEC §5 "Never requested", plus the advertising ID. */
    val FORBIDDEN_PERMISSIONS = setOf(
        "android.permission.READ_CONTACTS",
        "android.permission.WRITE_CONTACTS",
        "android.permission.GET_ACCOUNTS",
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION",
        "android.permission.READ_PHONE_STATE",
        "android.permission.READ_PHONE_NUMBERS",
        "android.permission.READ_CALL_LOG",
        "android.permission.CAMERA",
        "android.permission.READ_EXTERNAL_STORAGE",
        "android.permission.WRITE_EXTERNAL_STORAGE",
        "android.permission.MANAGE_EXTERNAL_STORAGE",
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_MEDIA_VIDEO",
        "android.permission.READ_MEDIA_AUDIO",
        "android.permission.QUERY_ALL_PACKAGES",
        "com.google.android.gms.permission.AD_ID",
    )

    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    private const val NETWORK_SECURITY_CONFIG = "@xml/network_security_config"
    private val URL = Regex("""(https?)://([A-Za-z0-9.-]+)""")

    /** One message per problem in a merged manifest; empty when it is clean. */
    fun checkManifest(manifestXml: String): List<String> = buildList {
        val manifest = parse(manifestXml)
        val application = manifest.children("application").singleOrNull()
        if (application == null) {
            add("no <application> element")
            return@buildList
        }
        if (application.getAttributeNS(ANDROID_NS, "usesCleartextTraffic") == "true") {
            add("android:usesCleartextTraffic is true: cleartext traffic must stay off")
        }
        val config = application.getAttributeNS(ANDROID_NS, "networkSecurityConfig")
        if (config != NETWORK_SECURITY_CONFIG) {
            add("android:networkSecurityConfig is '$config', expected '$NETWORK_SECURITY_CONFIG'")
        }
        val permissions = manifest.children("uses-permission") + manifest.children("uses-permission-sdk-23")
        permissions.map { it.getAttributeNS(ANDROID_NS, "name") }
            .filter { it in FORBIDDEN_PERMISSIONS }
            .forEach { add("$it: APP_SPEC §5 says it is never requested") }
    }

    /** Every URL literal's scheme and host in [dexFiles] (name to bytes), by dex file. */
    fun urls(dexFiles: Map<String, ByteArray>): Map<String, Set<Pair<String, String>>> =
        dexFiles.mapValues { (_, bytes) ->
            // Dex strings are MUTF-8; URLs are ASCII, so a byte-for-char read finds them.
            URL.findAll(String(bytes, Charsets.ISO_8859_1))
                .map { it.groupValues[1] to it.groupValues[2].lowercase().trimEnd('.') }
                .toSet()
        }

    /** One message per URL literal in [dexFiles] whose host isn't allowed; empty when clean. */
    fun checkDex(dexFiles: Map<String, ByteArray>): List<String> = buildList {
        urls(dexFiles).forEach { (name, found) ->
            found.forEach { (scheme, host) ->
                when {
                    host.matchesAny(CONTACTED_HOSTS) && scheme != "https" ->
                        add("$name: $scheme://$host: Valo's own hosts are HTTPS only")

                    host.matchesAny(CONTACTED_HOSTS) || host.matchesAny(TEXT_ONLY_HOSTS) -> Unit

                    else -> add("$name: $scheme://$host is not an allowed host (NetworkAccessRules)")
                }
            }
        }
    }

    private fun String.matchesAny(patterns: List<String>): Boolean = patterns.any { pattern ->
        if (pattern.startsWith("*.")) endsWith(pattern.removePrefix("*")) else this == pattern
    }

    private fun parse(xml: String): Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            isExpandEntityReferences = false
        }
        return factory.newDocumentBuilder().parse(xml.byteInputStream()).documentElement
    }

    private fun Element.children(name: String): List<Element> {
        val nodes = childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.filter { it.tagName == name }
    }
}
