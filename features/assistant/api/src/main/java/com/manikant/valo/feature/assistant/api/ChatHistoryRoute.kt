package com.manikant.valo.feature.assistant.api

import kotlinx.serialization.Serializable

/**
 * The chat history (K-01): past conversations by day, with search, delete and "Delete all
 * chats". Opened from the chat's top bar as a full screen with a back arrow; opening a
 * conversation goes back to the chat with it.
 */
@Serializable
data object ChatHistoryRoute
