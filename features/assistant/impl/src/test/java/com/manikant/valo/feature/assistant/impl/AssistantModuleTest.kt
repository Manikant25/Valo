package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.data.assistant.AssistantRuntime
import com.manikant.valo.core.data.assistant.ChatHistory
import com.manikant.valo.core.data.assistant.NoteRepository
import com.manikant.valo.core.data.assistant.SafetySource
import org.junit.Test
import org.koin.test.verify.verify

class AssistantModuleTest {

    /**
     * Every definition resolves once `:core:data` provides the runtime, the chat history, the
     * notes and the safety gate.
     */
    @Test
    fun `the module's definitions resolve`() {
        assistantModule.verify(
            extraTypes = listOf(
                AssistantRuntime::class,
                ChatHistory::class,
                NoteRepository::class,
                SafetySource::class,
                String::class,
            ),
        )
    }
}
