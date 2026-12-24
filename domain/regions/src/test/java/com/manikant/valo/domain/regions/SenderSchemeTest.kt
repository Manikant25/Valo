package com.manikant.valo.domain.regions

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SenderSchemeTest {

    private val scheme = SenderScheme { sender -> sender.removePrefix("N-").takeIf { sender.startsWith("N-") } }

    @Test
    fun `by default every sender the scheme reads may send alerts`() {
        assertTrue(scheme.sendsAlerts("N-XBANK"))
        assertFalse(scheme.sendsAlerts("+15550100"))
    }

    @Test
    fun `by default an institution's format accepts exactly the codes it names`() {
        val institution = setOf("XBANK", "XCARD")
        assertTrue(scheme.sentBy("XBANK", institution))
        assertTrue(scheme.sentBy("XCARD", institution))
        assertFalse(scheme.sentBy("XBANKS", institution))
        assertFalse(scheme.sentBy("YBANK", institution))
    }
}
