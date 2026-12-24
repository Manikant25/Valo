package com.manikant.valo.core.data.quickadd

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class VoiceInputTest {

    @Test
    fun `listens in the phone's English with its region`() {
        assertEquals("en-GB", VoiceLanguages.tagFor(Locale.UK))
        assertEquals("en-IN", VoiceLanguages.tagFor(Locale.forLanguageTag("en-IN")))
        assertEquals("en", VoiceLanguages.tagFor(Locale.ENGLISH))
    }

    @Test
    fun `other languages fall back to English until the parser reads them`() {
        assertEquals(VoiceLanguages.DEFAULT, VoiceLanguages.tagFor(Locale.GERMANY))
        assertEquals(VoiceLanguages.DEFAULT, VoiceLanguages.tagFor(Locale.forLanguageTag("hi-IN")))
        assertEquals("de-DE", VoiceLanguages.tagFor(Locale.GERMANY, supported = setOf("en", "de")))
    }

    @Test
    fun `recognizer errors map to what the user can do`() {
        assertEquals(VoiceFailure.NO_MATCH, voiceFailure(SpeechRecognizer.ERROR_NO_MATCH))
        assertEquals(VoiceFailure.NO_MATCH, voiceFailure(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        assertEquals(VoiceFailure.BUSY, voiceFailure(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
        assertEquals(VoiceFailure.BUSY, voiceFailure(SpeechRecognizer.ERROR_TOO_MANY_REQUESTS))
        assertEquals(VoiceFailure.PERMISSION_DENIED, voiceFailure(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS))
        assertEquals(VoiceFailure.LANGUAGE_UNAVAILABLE, voiceFailure(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED))
        assertEquals(VoiceFailure.LANGUAGE_UNAVAILABLE, voiceFailure(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE))
        assertEquals(VoiceFailure.OTHER, voiceFailure(SpeechRecognizer.ERROR_AUDIO))
        assertEquals(VoiceFailure.OTHER, voiceFailure(SpeechRecognizer.ERROR_NETWORK))
    }
}
