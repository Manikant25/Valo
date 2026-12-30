package com.manikant.valo.core.data.quickadd

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceLanguageChoiceTest {

    private fun choose(
        wanted: String,
        installed: List<String> = emptyList(),
        pending: List<String> = emptyList(),
        supported: List<String> = emptyList(),
    ) = chooseVoiceLanguage(wanted, installed, pending, supported)

    @Test
    fun `the phone's own language is used when its model is there`() {
        assertEquals(VoiceLanguageChoice.Listen("en-GB"), choose("en-GB", installed = listOf("en-US", "en-GB")))
    }

    @Test
    fun `another variant of the language stands in for a missing one`() {
        assertEquals(VoiceLanguageChoice.Listen("en-US"), choose("en-GB", installed = listOf("de-DE", "en-US")))
    }

    @Test
    fun `tags match without case and with underscores`() {
        assertEquals(VoiceLanguageChoice.Listen("en_gb"), choose("en-GB", installed = listOf("en-US", "en_gb")))
    }

    @Test
    fun `an installed variant wins over downloading the exact one`() {
        assertEquals(
            VoiceLanguageChoice.Listen("en-US"),
            choose("en-GB", installed = listOf("en-US"), supported = listOf("en-GB")),
        )
    }

    @Test
    fun `with nothing installed a download is asked for, the exact language first`() {
        assertEquals(
            VoiceLanguageChoice.Download("en-GB"),
            choose("en-GB", supported = listOf("en-IN", "en-GB", "en-US")),
        )
        assertEquals(VoiceLanguageChoice.Download("en-IN"), choose("en-GB", supported = listOf("en-US", "en-IN")))
    }

    @Test
    fun `a download already running is reported as such`() {
        assertEquals(
            VoiceLanguageChoice.Downloading,
            choose("en-GB", pending = listOf("en-US"), supported = listOf("en-GB")),
        )
    }

    @Test
    fun `another language never stands in`() {
        assertEquals(
            VoiceLanguageChoice.Unavailable,
            choose("en-GB", installed = listOf("de-DE"), supported = listOf("fr-FR")),
        )
    }
}
