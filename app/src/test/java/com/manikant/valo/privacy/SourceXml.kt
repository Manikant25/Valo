package com.manikant.valo.privacy

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The `android:` namespace of manifest and resource attributes. */
internal const val ANDROID_NS = "http://schemas.android.com/apk/res/android"

/**
 * A file of `:app`'s own `src/main` (unit tests run with the module directory as the working
 * directory), so these tests read the XML that ships, not a copy.
 */
internal fun appSource(path: String): File = File("src/main", path).also {
    check(it.isFile) { "Missing ${it.absolutePath}" }
}

/** Parses [xml] namespace-aware, with DTDs and external entities off. */
internal fun parseXml(xml: String): Element {
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        isExpandEntityReferences = false
    }
    return factory.newDocumentBuilder().parse(xml.byteInputStream()).documentElement
}

/** The direct child elements of this element called [name] (every child when [name] is null). */
internal fun Element.children(name: String? = null): List<Element> {
    val nodes = childNodes
    return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
        .filter { name == null || it.tagName == name }
}
