package com.manikant.valo.feature.assistant.impl.notify

/**
 * What the chat tells the system about a question while the user may be away (#292). The chat
 * calls [working] when a question starts and [idle] when it ends, however it ends; between the
 * two, leaving Valo keeps it alive so the answer isn't lost. An answer that ends while Valo isn't
 * visible is announced with [ready], and opening its conversation takes that notice away
 * ([clear]).
 */
internal interface AnswerNotices {
    fun working()

    fun idle()

    /**
     * The answer to [question] in conversation [conversationId] is ready, or [failed]. A null
     * [conversationId] (it couldn't be saved) opens the chat as it is.
     */
    fun ready(conversationId: Long?, question: String, failed: Boolean)

    fun clear(conversationId: Long)

    companion object {
        /** Nothing is shown: tests and previews. */
        val NONE: AnswerNotices = object : AnswerNotices {
            override fun working() = Unit

            override fun idle() = Unit

            override fun ready(conversationId: Long?, question: String, failed: Boolean) = Unit

            override fun clear(conversationId: Long) = Unit
        }
    }
}
