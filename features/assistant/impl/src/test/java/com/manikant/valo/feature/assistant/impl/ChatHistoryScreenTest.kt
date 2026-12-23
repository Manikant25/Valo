package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.data.assistant.ChatHistory
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.ChatRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatHistoryScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val history = ChatHistory.inMemory()
    private val opened = mutableListOf<Long>()

    private fun keep(title: String, answer: String): Long = runBlocking {
        val chat = history.start(title)
        history.save(chat.id, ChatRecord(history.nextRecordId(), "q", title))
        history.save(chat.id, ChatRecord(history.nextRecordId(), "a", answer))
        chat.id
    }

    private fun show() = rule.setContent {
        ValoTheme {
            val viewModel = remember { ChatHistoryViewModel(history, ChatSwitch()) }
            val state by viewModel.state.collectAsStateWithLifecycle()
            // The menu sits in the app's top bar, above the screen.
            Column {
                ChatHistoryMenu(enabled = !state.isEmpty, onDeleteAll = viewModel::deleteAll)
                ChatHistoryScreen(
                    state,
                    ChatHistoryActions(
                        onQueryChange = viewModel::onQueryChange,
                        onOpen = { opened += it },
                        onDelete = viewModel::delete,
                        onUndo = viewModel::undo,
                        onUndoGone = viewModel::undoGone,
                        onDeleteAll = viewModel::deleteAll,
                    ),
                )
            }
        }
    }

    @Test
    fun `today's conversations show with their preview, and one opens`() {
        val rent = keep("Did rent go out?", "Yes, on 5 Dec.")
        show()

        rule.onNodeWithText("Today").assertExists()
        rule.onNodeWithText("Yes, on 5 Dec.").assertExists()
        rule.onNodeWithText("2 messages").assertExists()
        rule.onNodeWithText("Did rent go out?").performClick()
        assertEquals(listOf(rent), opened)
    }

    @Test
    fun `search narrows the list, and says when nothing matches`() {
        keep("Did rent go out?", "Yes, on 5 Dec.")
        keep("Fuel this month?", "Fuel came to 2,100.")
        show()

        rule.onNodeWithTag(CHAT_HISTORY_SEARCH_TEST_TAG).performTextInput("fuel")
        rule.onNodeWithText("Did rent go out?").assertDoesNotExist()
        rule.onNodeWithText("Fuel this month?").assertExists()

        rule.onNodeWithContentDescription("Clear search").performClick()
        rule.onNodeWithTag(CHAT_HISTORY_SEARCH_TEST_TAG).performTextInput("insurance")
        rule.onNodeWithText("No chats match “insurance”").assertExists()
    }

    @Test
    fun `a deleted chat can be put back with undo`() {
        keep("Did rent go out?", "Yes, on 5 Dec.")
        show()

        rule.onNodeWithContentDescription("Delete chat Did rent go out?").performClick()
        rule.onNodeWithText("Did rent go out?").assertDoesNotExist()
        rule.onNodeWithText("Chat deleted").assertExists()
        rule.onNodeWithText("Undo").performClick()

        rule.onNodeWithText("Did rent go out?").assertExists()
    }

    @Test
    fun `delete all asks first, then empties the history`() {
        keep("Did rent go out?", "Yes, on 5 Dec.")
        show()

        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Delete all chats").performClick()
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithText("Did rent go out?").assertExists()

        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Delete all chats").performClick()
        rule.onNodeWithText("Delete all").performClick()
        rule.onNodeWithText("No chats yet").assertExists()
        assertEquals(emptyList<Any>(), runBlocking { history.conversations() })
    }
}
