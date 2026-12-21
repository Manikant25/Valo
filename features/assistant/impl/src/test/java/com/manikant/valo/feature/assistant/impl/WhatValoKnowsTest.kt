package com.manikant.valo.feature.assistant.impl

import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.data.assistant.NoteRepository
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.UserNote
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Instant

@RunWith(AndroidJUnit4::class)
class WhatValoKnowsTest {

    @get:Rule
    val rule = createComposeRule()

    private val repository = FakeNotes(
        listOf(
            UserNote("n1", "8,000 to Ramesh is rent", Instant.fromEpochMilliseconds(1)),
            UserNote("n2", "Gym is a yearly plan", Instant.fromEpochMilliseconds(2)),
        ),
    )

    private fun show() = rule.setContent {
        ValoTheme {
            val viewModel = remember { WhatValoKnowsViewModel(repository) }
            val state by viewModel.state.collectAsStateWithLifecycle()
            WhatValoKnowsScreen(
                state,
                WhatValoKnowsActions(viewModel::add, viewModel::update, viewModel::delete, viewModel::forgetAll),
            )
        }
    }

    @Test
    fun `notes can be added, edited and deleted`() {
        show()
        rule.onNodeWithText("8,000 to Ramesh is rent").assertExists()

        rule.onAllNodesWithText("Delete")[1].performClick()
        rule.onNodeWithText("Gym is a yearly plan").assertDoesNotExist()

        rule.onNodeWithText("Edit").performClick()
        rule.onNodeWithTag(NOTE_FIELD_TEST_TAG).performTextClearance()
        rule.onNodeWithTag(NOTE_FIELD_TEST_TAG).performTextInput("8,000 to Ramesh is rent, on the 5th")
        rule.onNodeWithText("Save").performClick()

        rule.onNodeWithText("Add a note").performClick()
        rule.onNodeWithTag(NOTE_FIELD_TEST_TAG).performTextInput("The card ending 4242 is my partner's")
        rule.onNodeWithText("Save").performClick()

        rule.waitForIdle()
        assertEquals(
            listOf("8,000 to Ramesh is rent, on the 5th", "The card ending 4242 is my partner's"),
            repository.state.value.map { it.text },
        )
    }

    @Test
    fun `forgetting everything asks first, then deletes every note`() {
        show()
        rule.onNodeWithText("Forget everything about me").performClick()
        rule.onNodeWithText("This deletes every note. Your transactions stay.").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(2, repository.state.value.size)

        rule.onNodeWithText("Forget everything about me").performClick()
        rule.onNodeWithText("Forget").performClick()
        rule.onNodeWithText("No notes yet").assertExists()
        assertEquals(emptyList<UserNote>(), repository.state.value)
    }

    private class FakeNotes(initial: List<UserNote>) : NoteRepository {
        val state = MutableStateFlow(initial)
        override val notes = state

        override suspend fun all() = state.value

        override suspend fun add(text: String): UserNote =
            UserNote("n${state.value.size + 10}", text.trim(), Instant.fromEpochMilliseconds(3)).also { note ->
                state.update { it + note }
            }

        override suspend fun update(id: String, text: String) =
            state.update { notes -> notes.map { if (it.id == id) it.copy(text = text.trim()) else it } }

        override suspend fun delete(id: String) = state.update { notes -> notes.filterNot { it.id == id } }

        override suspend fun forgetAll() = state.update { emptyList() }
    }
}
