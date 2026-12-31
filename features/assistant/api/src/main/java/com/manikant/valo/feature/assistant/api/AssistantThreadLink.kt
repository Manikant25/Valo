package com.manikant.valo.feature.assistant.api

/**
 * `valo://assistant/<thread id>` (#292): the chat with conversation [conversationId] open, at its
 * last answer. An "answer ready" notification opens it. Not a NavHost destination: the shell asks
 * [ChatThreadOpener] for the conversation and then opens [AssistantRoute].
 */
data class AssistantThreadLink(val conversationId: Long) {
    companion object {
        const val ADDRESS_PREFIX = "valo://assistant/"

        fun address(conversationId: Long): String = ADDRESS_PREFIX + conversationId

        /** The link [address] names, or `null` when it isn't a thread's address. */
        fun parse(address: String?): AssistantThreadLink? = address
            ?.takeIf { it.startsWith(ADDRESS_PREFIX) }
            ?.removePrefix(ADDRESS_PREFIX)
            ?.takeIf { id -> id.isNotEmpty() && id.all(Char::isDigit) }
            ?.toLongOrNull()
            ?.let(::AssistantThreadLink)
    }
}

/**
 * Opens a conversation in the chat (#292). Kept until the chat is ready for it, so it works on a
 * cold start too, when the chat isn't there yet.
 */
fun interface ChatThreadOpener {
    fun open(conversationId: Long)
}
