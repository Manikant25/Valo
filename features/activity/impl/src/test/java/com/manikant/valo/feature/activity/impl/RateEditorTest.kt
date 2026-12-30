package com.manikant.valo.feature.activity.impl

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A-02's Set a rate on a payment in another currency with no rate yet. */
@RunWith(AndroidJUnit4::class)
class RateEditorTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun setARateOpensTheFieldAndSavesWhatWasTyped() {
        val set = mutableListOf<String?>()
        val base = checkNotNull(ActivityPreviewData.detail("t2"))
        val detail = base.copy(
            fx = FxDetail(
                charged = Money(1_200, Currency.EUR),
                home = null,
                rate = null,
                source = null,
                day = base.row.date,
            ),
        )
        compose.setContent {
            ValoTheme { TransactionDetailPane(detail, DetailActions(onSetRate = { set += it })) }
        }

        compose.onNodeWithTag(ACTIVITY_SET_RATE_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(ACTIVITY_RATE_FIELD_TEST_TAG).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(ACTIVITY_RATE_FIELD_TEST_TAG).performTextReplacement("90.5")
        compose.onNodeWithTag(ACTIVITY_RATE_SAVE_TEST_TAG).performScrollTo().performClick()

        assertEquals(listOf<String?>("90.5"), set)
    }

    @Test
    fun setARateWorksFromTheActivityScreen() {
        val set = mutableListOf<String?>()
        compose.setContent {
            ValoTheme {
                ActivityScreen(
                    state = ActivityPreviewData.state,
                    today = ActivityPreviewData.today,
                    detailOf = { id ->
                        ActivityPreviewData.detail(id)?.let {
                            it.copy(fx = FxDetail(Money(1_200, Currency.EUR), null, null, null, it.row.date))
                        }
                    },
                    onSetRate = { _, text -> set += text },
                )
            }
        }
        compose.onAllNodesWithText("Green Basket")[0].performClick()
        compose.onNodeWithTag(ACTIVITY_SET_RATE_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(ACTIVITY_RATE_FIELD_TEST_TAG).performScrollTo().assertIsDisplayed()
    }
}
