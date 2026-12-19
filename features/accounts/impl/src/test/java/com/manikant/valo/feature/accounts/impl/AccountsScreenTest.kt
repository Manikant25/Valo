package com.manikant.valo.feature.accounts.impl

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** C-01 on a phone: the list, opening one instrument, confirming it, and the privacy eye. */
@RunWith(AndroidJUnit4::class)
class AccountsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val confirmed = mutableListOf<InstrumentEdit>()
    private val notMine = mutableListOf<String>()
    private val restored = mutableListOf<String>()

    private fun show(state: AccountsUiState, hidden: Boolean = false) {
        compose.setContent {
            ValoTheme {
                CompositionLocalProvider(LocalPrivacyMode provides hidden) {
                    AccountsScreen(
                        state = state,
                        actions = AccountsActions(
                            onConfirm = { confirmed += it },
                            onNotMine = { notMine += it },
                            onRestore = { restored += it },
                        ),
                    )
                }
            }
        }
    }

    @Test
    fun emptyStateSaysWhatWillAppear() {
        show(AccountsUiState.Empty)
        compose.onNodeWithTag(ACCOUNTS_EMPTY_TAG).assertIsDisplayed()
    }

    @Test
    fun aDiscoveredCardIsRenamedAndConfirmed() {
        show(AccountsPreviewData.ready)
        val card = AccountsPreviewData.card

        compose.onNodeWithTag(rowTag(card.id)).performClick()
        compose.onNodeWithTag(LABEL_FIELD_TAG).performTextReplacement("Travel card")
        compose.onNodeWithTag(CONFIRM_TAG).performScrollTo().performClick()

        assertEquals("Travel card", confirmed.single().label)
        assertEquals(card.id, confirmed.single().id)
    }

    @Test
    fun notMineAndBack() {
        show(AccountsPreviewData.ready)

        compose.onNodeWithTag(rowTag(AccountsPreviewData.card.id)).performClick()
        compose.onNodeWithTag(NOT_MINE_TAG).performScrollTo().performClick()
        assertEquals(listOf(AccountsPreviewData.card.id), notMine)
    }

    @Test
    fun aNotMineInstrumentCanBeTakenBack() {
        show(AccountsPreviewData.ready)
        val parent = AccountsPreviewData.parent

        compose.onNodeWithTag(ACCOUNTS_LIST_TAG).performScrollToNode(hasTestTag(rowTag(parent.id)))
        compose.onNodeWithTag(rowTag(parent.id)).performClick()
        compose.onNodeWithTag(ITS_MINE_TAG).performClick()
        assertEquals(listOf(parent.id), restored)
    }

    @Test
    fun balancesFollowThePrivacyEye() {
        show(AccountsPreviewData.ready, hidden = true)
        val account = AccountsPreviewData.account
        compose.onNodeWithTag(ACCOUNTS_LIST_TAG).performScrollToNode(hasTestTag(rowTag(account.id)))
        compose.onNodeWithText(account.label).assertIsDisplayed()
        compose.onNodeWithText("₹46,800").assertDoesNotExist()
    }
}
