package com.manikant.valo.core.data.notify

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Valo's own switches for the notifications of its background work (#292), next to the alert
 * switches in Alerts' settings, and each also a channel in the system's settings. Both start on.
 *
 * - [backgroundReading]: the ongoing notification while the model reads new messages. Off, the
 *   reading runs as plain background work, which Android may cut short.
 * - [answersReady]: "Valo has your answer" when a question left running ends, and the short
 *   service that keeps it alive meanwhile. Off, the answer waits in the chat.
 */
interface NoticeSwitches {
    val backgroundReading: Flow<Boolean>
    val answersReady: Flow<Boolean>

    companion object {
        /** Both on: builds without the alerts' settings, and tests. */
        val ON: NoticeSwitches = object : NoticeSwitches {
            override val backgroundReading: Flow<Boolean> = flowOf(true)
            override val answersReady: Flow<Boolean> = flowOf(true)
        }
    }
}
