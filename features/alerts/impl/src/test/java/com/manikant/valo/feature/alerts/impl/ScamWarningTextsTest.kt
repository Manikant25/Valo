package com.manikant.valo.feature.alerts.impl

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * The scam warning texts need human review (PROJECT §9). This pins `scam_warning_strings.xml`:
 * when the test fails, the texts changed. Get the change reviewed by a person, then put the new
 * hash here in the same pull request, so the review shows up in the diff.
 */
class ScamWarningTextsTest {

    @Test
    fun `the scam warning texts are the reviewed ones`() {
        val file = File("src/main/res/values/scam_warning_strings.xml")
        val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals("scam_warning_strings.xml changed: it needs human review, then update REVIEWED", REVIEWED, hash)
    }

    private companion object {
        const val REVIEWED = "6a2f2cb337a65d20398194f0228597e70fb7be8eb16a2503a059c83e19d8875a"
    }
}
