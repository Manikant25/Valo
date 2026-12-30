package com.manikant.valo.core.data.speech

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class SpeechOutputTest {

    private fun voice(
        name: String,
        tag: String,
        network: Boolean = false,
        quality: Int = Voice.QUALITY_NORMAL,
        latency: Int = Voice.LATENCY_NORMAL,
        features: Set<String> = emptySet(),
    ) = Voice(name, Locale.forLanguageTag(tag), quality, latency, network, features)

    @Test
    fun `a voice that needs the network is never picked`() {
        val voices = listOf(
            voice("en-in-network", "en-IN", network = true, quality = Voice.QUALITY_VERY_HIGH),
            voice("en-us-local", "en-US"),
        )
        assertEquals("en-us-local", offlineVoice(voices, Locale.forLanguageTag("en-IN"))?.name)
    }

    @Test
    fun `a voice not downloaded yet doesn't count`() {
        val voices =
            listOf(voice("en-in-local", "en-IN", features = setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)))
        assertNull(offlineVoice(voices, Locale.forLanguageTag("en-IN")))
    }

    @Test
    fun `the same region wins, then quality, then speed`() {
        val voices = listOf(
            voice("en-gb-best", "en-GB", quality = Voice.QUALITY_VERY_HIGH),
            voice("en-in-slow", "en-IN", quality = Voice.QUALITY_HIGH, latency = Voice.LATENCY_HIGH),
            voice("en-in-quick", "en-IN", quality = Voice.QUALITY_HIGH, latency = Voice.LATENCY_LOW),
            voice("en-in-plain", "en-IN", quality = Voice.QUALITY_NORMAL),
        )
        assertEquals("en-in-quick", offlineVoice(voices, Locale.forLanguageTag("en-IN"))?.name)
        assertEquals("en-gb-best", offlineVoice(voices, Locale.forLanguageTag("en-US"))?.name)
    }

    @Test
    fun `no voice in the language means none`() {
        assertNull(offlineVoice(listOf(voice("de-local", "de-DE")), Locale.forLanguageTag("en-IN")))
    }

    @Test
    fun `short text is one piece`() {
        assertEquals(listOf("You spent 200 rupees."), speechChunks("  You spent 200 rupees. ", limit = 100))
        assertTrue(speechChunks("   ", limit = 100).isEmpty())
    }

    @Test
    fun `long text splits after sentences, under the limit`() {
        val text = "First sentence here. Second one is here. Third."
        val chunks = speechChunks(text, limit = 25)
        assertEquals(listOf("First sentence here.", "Second one is here.", "Third."), chunks)
        assertTrue(chunks.all { it.length <= 25 })
    }

    @Test
    fun `without a sentence end it splits at a space, else anywhere`() {
        assertEquals(listOf("alpha beta", "gamma"), speechChunks("alpha beta gamma", limit = 12))
        assertEquals(listOf("abcde", "fghij"), speechChunks("abcdefghij", limit = 5))
    }
}
