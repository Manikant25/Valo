package com.manikant.valo.core.model

/**
 * One bubble of the chat as kept on the phone (K-01 "History: stored locally"). [id] orders the
 * chat; [body] is the chat screen's own encoding of the bubble, which the store never reads.
 */
data class ChatRecord(val id: Long, val body: String)
