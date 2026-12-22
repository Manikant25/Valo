package com.manikant.valo.feature.assistant.impl

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * The fixed safety texts need human review (PROJECT §9). This pins `safety_strings.xml`: when the
 * test fails, the texts changed. Get the change reviewed by a person, then put the new hash here
 * in the same pull request, so the review shows up in the diff.
 */
class SafetyTextsTest {

    @Test
    fun `the safety texts are the reviewed ones`() {
        val file = File("src/main/res/values/safety_strings.xml")
        val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals("safety_strings.xml changed: it needs human review, then update REVIEWED", REVIEWED, hash)
    }

    private companion object {
        const val REVIEWED = "f7414bdb6a5642ec1d50b4fcdaf0c1790a5b94a82e19da2f8c16b5bfa4bbf681"
    }
}
