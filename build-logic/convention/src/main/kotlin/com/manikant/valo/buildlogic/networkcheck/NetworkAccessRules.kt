package com.manikant.valo.buildlogic.networkcheck

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The network audit (APP_SPEC §5, §11; PLAN S6): what a release build of Valo may reach and ask
 * for. Pure logic, so it can be unit-tested without Gradle; [CheckNetworkAccessTask] feeds it each
 * release variant's merged manifest and the dex files and native libraries of its APKs.
 *
 * The binary check finds every `http://` or `https://` literal in the code that ships (dex files
 * and native libraries, the app's and every library's) and allows only the hosts below. A URL put
 * together at run time from pieces would not show up, so the download host stays a single literal
 * constant.
 */
object NetworkAccessRules {

    /**
     * Hosts Valo connects to, read from the two downloads' own allow-lists: the model's
     * (`ModelHosts.kt` in `:ai:modelstore`, #46: `DOWNLOAD_HOST` and its subdomains, and subdomains
     * of `CDN_DOMAIN`, the hosts `ModelHosts.isAllowedHost` accepts) and the daily exchange-rate
     * file's, when the user turned it on (`RateHosts.kt` in `:core:data`: `RATE_HOST` only).
     */
    fun contactedHosts(modelHostsSource: String, rateHostsSource: String): List<String> {
        fun constant(source: String, name: String): String =
            Regex("""const val $name = "([A-Za-z0-9.-]+)"""").find(source)?.groupValues?.get(1)
                ?: throw IllegalArgumentException("No const val $name in the hosts file")
        val download = constant(modelHostsSource, "DOWNLOAD_HOST")
        return listOf(
            download,
            "*.$download",
            "*.${constant(modelHostsSource, "CDN_DOMAIN")}",
            constant(rateHostsSource, "RATE_HOST"),
        )
    }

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
        // Gson's malformed-JSON message and kotlin-reflect's "file an issue" message.
        "github.com",
        "kotl.in",
        // The model licence notice (ModelCatalog), shown to the user, never fetched by Valo.
        "www.apache.org",
        // Native libraries (SQLCipher, LiteRT, LiteRT-LM, androidx): source links and JSON Schema ids.
        "android.googlesource.com",
        "www.tensorflow.org",
        "json-schema.org",
        // ML Kit's OCR library (receipt scanning, #304): "See http://b/24559754." in an error
        // message, a Google bug reference, not a host.
        "b",
    )

    /**
     * Usage-statistics uploaders that must never be registered (#304): Google's data-transport "CCT"
     * backend, which ML Kit brings in to send its usage stats to Google. `:core:data`'s manifest
     * unregisters it (its classes stay, as ML Kit refers to them); this fails the build if a library
     * update registers it again. Its upload URL is scrambled in the code, so the URL check can't see
     * it: the manifest registration is what turns it on.
     */
    val FORBIDDEN_COMPONENTS = listOf("com.google.android.datatransport.cct")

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
        application.descendants()
            .flatMap { listOf(it.getAttributeNS(ANDROID_NS, "name"), it.getAttributeNS(ANDROID_NS, "value")) }
            .filter { value -> FORBIDDEN_COMPONENTS.any { it in value } }
            .distinct()
            .forEach { add("$it: a usage-statistics uploader (FORBIDDEN_COMPONENTS)") }
    }

    /** Every URL literal's scheme and host in [dexFiles] (name to bytes), by dex file. */
    fun urls(dexFiles: Map<String, ByteArray>): Map<String, Set<Pair<String, String>>> =
        dexFiles.mapValues { (_, bytes) ->
            // Dex strings are MUTF-8; URLs are ASCII, so a byte-for-char read finds them.
            URL.findAll(String(bytes, Charsets.ISO_8859_1))
                .map { it.groupValues[1] to it.groupValues[2].lowercase().trimEnd('.') }
                .toSet()
        }

    /**
     * One message per URL literal in [dexFiles] whose host is neither in [contacted] (see
     * [contactedHosts]) nor text-only; empty when clean.
     */
    fun checkDex(dexFiles: Map<String, ByteArray>, contacted: List<String>): List<String> = buildList {
        urls(dexFiles).forEach { (name, found) ->
            found.forEach { (scheme, host) ->
                when {
                    host.matchesAny(contacted) && scheme != "https" ->
                        add("$name: $scheme://$host: Valo's own hosts are HTTPS only")

                    host.matchesAny(contacted) || host.matchesAny(TEXT_ONLY_HOSTS) -> Unit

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

    private fun Element.descendants(): List<Element> {
        val nodes = getElementsByTagName("*")
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    private fun Element.children(name: String): List<Element> {
        val nodes = childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.filter { it.tagName == name }
    }
}
