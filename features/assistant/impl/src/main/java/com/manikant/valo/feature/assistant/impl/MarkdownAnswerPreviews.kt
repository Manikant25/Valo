package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

// Formatted answers (#274) in Valo's bubble, on synthetic figures only. Each preview is a
// screenshot test (AssistantScreenshots), light and dark.

private val ELEMENTS = """
    You spent **₹13,392** in December, *a little* more than November.

    ### Where it went
    - **Rent** stayed at ₹9,000
    - Food rose to ₹2,100
      - mostly `food_delivery`
    - Fuel fell to ₹840

    1. Pay the card bill first
    2. Then the phone bill

    > One payment of ₹450 is still pending.
""".trimIndent()

private val TABLE = """
    Here's how the months compare:

    | Month | Spent | Change |
    |---|---:|---:|
    | October | ₹11,050 | −4% |
    | November | ₹12,400 | +12% |
    | December | ₹13,392 | +8% |
""".trimIndent()

/** Wider than any bubble: on the cover screen it scrolls sideways. */
private val WIDE_TABLE = """
    | Category | October | November | December | Change |
    |---|---:|---:|---:|---:|
    | Groceries and household | ₹4,120.50 | ₹4,480.00 | ₹4,902.25 | +9% |
    | Eating out | ₹1,860 | ₹2,240 | ₹2,100 | −6% |
""".trimIndent()

/** Half-written answers as they stream: nothing shows as raw syntax. */
private val STREAMING = listOf(
    "You spent **₹13,3",
    listOf("Your top costs:", "", "- Rent ₹9,000", "-").joinToString("\n"),
    listOf("| Month | Spent |", "|---|---:|", "| November | ₹12,400 |", "| Decem").joinToString("\n"),
)

/** What a model might get wrong: none of it shows as syntax soup. */
private val MALFORMED = """
    You spent **₹2,100 on food, see [details](https://example.com) ![chart](https://example.com/c.png)

    | Month | Spent |
    | November | ₹12,400 |
    | December | ₹13,392 |

    - One
      - Two
        - Three, nested too deep
""".trimIndent()

@ValoPreviews
@Composable
private fun MarkdownElementsPreview() {
    PreviewBubbles(WIDE, listOf(ELEMENTS, TABLE))
}

@ValoPreviews
@Composable
private fun MarkdownNarrowPreview() {
    PreviewBubbles(COVER_SCREEN, listOf(TABLE, WIDE_TABLE))
}

@ValoPreviews
@Composable
private fun MarkdownStreamingPreview() {
    PreviewBubbles(COVER_SCREEN, STREAMING, streaming = true)
}

@ValoPreviews
@Composable
private fun MarkdownMalformedPreview() {
    PreviewBubbles(COVER_SCREEN, listOf(MALFORMED))
}

@Composable
private fun PreviewBubbles(width: Dp, answers: List<String>, streaming: Boolean = false) {
    ValoPreviewTheme {
        Column(
            Modifier.width(width).padding(ValoTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            answers.forEachIndexed { i, text ->
                ValoBubble(
                    ChatMessage.FromValo(
                        id = i.toLong(),
                        text = text,
                        streaming = streaming,
                    ),
                    onHowValoGotThis = {
                    },
                )
            }
        }
    }
}

/** The Fold4's cover screen is about 344 dp wide; the unfolded screen gives a bubble its full width. */
private val COVER_SCREEN = 344.dp
private val WIDE = 420.dp
