package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.ai.assistant.AssistantEvent
import com.manikant.valo.ai.assistant.AssistantRequest
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.assistant.AssistantRuntime
import com.manikant.valo.core.data.assistant.AssistantStatus
import com.manikant.valo.feature.assistant.impl.notify.AnswerNotices
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow

/** The chat's runtime in tests: runs [script], counting what it was asked to do. */
internal class FakeChatRuntime : AssistantRuntime {
    override val status = MutableStateFlow<AssistantStatus>(AssistantStatus.Ready)
    override val currentStatus: AssistantStatus get() = status.value
    var script: () -> Flow<AssistantEvent> = { flow {} }
    val requests = mutableListOf<AssistantRequest>()
    var numbering: NumberingStyle? = null

    override fun ask(request: AssistantRequest, numbering: NumberingStyle): Flow<AssistantEvent> {
        requests += request
        this.numbering = numbering
        return script()
    }

    var backgrounded = 0

    override suspend fun onBackground() {
        backgrounded++
    }

    var prepared = 0

    override suspend fun prepare() {
        prepared++
    }

    var refreshed = 0

    override suspend fun refreshModel() {
        refreshed++
    }
}

/** Records what the chat told the system about its questions (#292). */
internal class FakeAnswerNotices : AnswerNotices {
    val calls = mutableListOf<String>()

    override fun working() {
        calls += "working"
    }

    override fun idle() {
        calls += "idle"
    }

    override fun ready(conversationId: Long?, question: String, failed: Boolean) {
        calls += "ready $conversationId $question $failed"
    }

    override fun clear(conversationId: Long) {
        calls += "clear $conversationId"
    }
}
