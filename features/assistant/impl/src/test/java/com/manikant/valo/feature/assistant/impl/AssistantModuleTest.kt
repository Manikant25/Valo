package com.manikant.valo.feature.assistant.impl

import androidx.lifecycle.Lifecycle
import com.manikant.valo.core.data.assistant.AssistantRuntime
import com.manikant.valo.core.data.assistant.ChatHistory
import com.manikant.valo.core.data.assistant.NoteRepository
import com.manikant.valo.core.data.assistant.SafetySource
import com.manikant.valo.core.data.quickadd.VoiceInput
import com.manikant.valo.core.data.speech.ReadAloudSetting
import com.manikant.valo.core.data.speech.SpeechOutput
import kotlinx.coroutines.CoroutineScope
import org.junit.Test
import org.koin.test.verify.verify

class AssistantModuleTest {

    /**
     * Every definition resolves once `:core:data` provides the runtime, the chat history, the
     * notes, the safety gate and the voice input.
     */
    @Test
    fun `the module's definitions resolve`() {
        assistantModule.verify(
            extraTypes = listOf(
                AssistantRuntime::class,
                ChatHistory::class,
                NoteRepository::class,
                SafetySource::class,
                VoiceInput::class,
                SpeechOutput::class,
                ReadAloudSetting::class,
                // The listening language (a `() -> String`) is built in the definition.
                Function0::class,
                String::class,
                // The question runner (#292): the app's lifecycle and its own scope, built in the definition.
                Lifecycle::class,
                CoroutineScope::class,
            ),
        )
    }
}
