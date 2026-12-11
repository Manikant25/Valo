package com.manikant.valo.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ValoDeepLinksTest {

    @Test
    fun everyAddressIsUniqueAndUsesTheValoScheme() {
        val patterns = ValoDeepLinks.table.map { it.uriPattern }
        assertEquals(patterns.distinct(), patterns)
        assertTrue(patterns.all { it.startsWith("${ValoDeepLinks.SCHEME}://") })
    }

    @Test
    fun everyMainSectionHasAnAddress() {
        val routes = ValoDeepLinks.table.map { it.route }
        TopLevelDestination.entries.forEach { section ->
            assertTrue("$section has no deep link", section.route in routes)
        }
    }
}
