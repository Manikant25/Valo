package com.manikant.valo.core.model

import kotlin.time.Instant

/**
 * One bubble of the chat as kept on the phone (K-01 "History: stored locally"). [id] orders the
 * chat; [body] is the chat screen's own encoding of the bubble, which the store never reads.
 * [text] is the bubble's words as plain text, for the history's search and preview; null when
 * not known yet (bubbles saved before conversations had it).
 */
data class ChatRecord(val id: Long, val body: String, val text: String? = null)

/**
 * One conversation of the chat (K-01 history): its bubbles share [id]. [title] is made from the
 * first question; [createdAt] is when it started and [updatedAt] when a bubble was last saved.
 */
data class ChatConversation(val id: Long, val title: String, val createdAt: Instant, val updatedAt: Instant)

/**
 * A conversation as the history lists it: how many bubbles it has, and [preview], the words of
 * its latest bubble that has any (or, in a search, of the latest bubble that matched).
 */
data class ChatConversationSummary(val conversation: ChatConversation, val messageCount: Int, val preview: String)

/** A deleted conversation with its bubbles, kept by the caller so "Undo" can put it back. */
data class DeletedChatConversation(val conversation: ChatConversation, val records: List<ChatRecord>)
