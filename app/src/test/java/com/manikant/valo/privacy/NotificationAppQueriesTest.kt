package com.manikant.valo.privacy

import com.manikant.valo.di.BUNDLED_PACKS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The manifest's `<queries>` names exactly the bundled packs' bank and payment apps: O-07 can tell
 * which of them are installed and show their names, and Valo asks about nothing else. Package
 * visibility comes from these names only: never `QUERY_ALL_PACKAGES`, never an intent query that
 * would match every app.
 */
class NotificationAppQueriesTest {

    private val manifest = parseXml(appSource("AndroidManifest.xml").readText())

    @Test
    fun theQueriesNameExactlyThePacksNotificationApps() {
        val queried = manifest.children("queries").flatMap { it.children("package") }
            .map { it.getAttributeNS(ANDROID_NS, "name") }
        assertEquals("no duplicates", queried.size, queried.toSet().size)
        assertEquals(BUNDLED_PACKS.flatMap { it.notificationApps }.toSortedSet(), queried.toSortedSet())
    }

    @Test
    fun visibilityComesFromPackageNamesOnly() {
        val queries = manifest.children("queries")
        assertFalse(queries.any { query -> query.children().any { it.tagName != "package" } })
        val permissions = manifest.children("uses-permission").map { it.getAttributeNS(ANDROID_NS, "name") }
        assertFalse("android.permission.QUERY_ALL_PACKAGES" in permissions)
    }
}
