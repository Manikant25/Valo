package com.manikant.valo.navigation

import com.manikant.valo.feature.assistant.api.AssistantRoute
import com.manikant.valo.feature.assistant.api.AssistantThreadLink
import com.manikant.valo.feature.assistant.api.ScamCheckRoute
import com.manikant.valo.feature.home.api.HomeRoute
import com.manikant.valo.shortcuts.AppShortcuts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun anAddressResolvesToItsRouteAndAnythingElseToNothing() {
        assertEquals(HomeRoute, ValoDeepLinks.resolve("valo://home"))
        assertEquals(ScamCheckRoute(), ValoDeepLinks.resolve("valo://scam-check"))
        assertNull(ValoDeepLinks.resolve("valo://home/extra"))
        assertNull(ValoDeepLinks.resolve("https://home"))
        assertNull(ValoDeepLinks.resolve(null))
    }

    /** #292: an "answer ready" notification opens its chat thread; nothing else parses as one. */
    @Test
    fun aChatThreadAddressResolvesToItsThread() {
        assertEquals(AssistantThreadLink(42), ValoDeepLinks.resolve("valo://assistant/42"))
        assertEquals("valo://assistant/42", AssistantThreadLink.address(42))
        assertEquals(AssistantRoute, ValoDeepLinks.resolve("valo://assistant"))
        assertNull(ValoDeepLinks.resolve("valo://assistant/"))
        assertNull(ValoDeepLinks.resolve("valo://assistant/-1"))
        assertNull(ValoDeepLinks.resolve("valo://assistant/12x"))
        assertNull(ValoDeepLinks.resolve("valo://assistant/99999999999999999999"))
        assertNull(ValoDeepLinks.resolve("https://assistant/42"))
    }

    /** W-02: every app shortcut opens a screen in the table. */
    @Test
    fun everyAppShortcutOpensAnAddressInTheTable() {
        AppShortcuts.all.forEach { shortcut ->
            assertNotNull("${shortcut.id} opens nothing", ValoDeepLinks.resolve(shortcut.address))
        }
        assertEquals(AppShortcuts.all.map { it.id }.distinct(), AppShortcuts.all.map { it.id })
    }
}
