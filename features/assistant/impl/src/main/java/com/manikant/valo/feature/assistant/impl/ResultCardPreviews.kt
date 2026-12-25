package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

// Synthetic tool results for the chart card previews: no real data.

private fun preview(tool: String, result: String): ResultCard =
    checkNotNull(ResultCard.of(listOf(ToolOutcome.Done(ToolCall(tool), Json.parseToJsonElement(result).jsonObject))))

@Composable
private fun PreviewCards(cards: List<ResultCard>) {
    ValoPreviewTheme {
        Column(
            Modifier.width(PREVIEW_WIDTH.dp).padding(ValoTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            cards.forEach { ResultCardView(it, onHowValoGotThis = {}, animate = false) }
        }
    }
}

@ValoPreviews
@Composable
private fun SpendingCardsPreview() {
    PreviewCards(
        listOf(
            ResultCard.of(listOf(AssistantPreviewData.spendRun))!!,
            preview(
                "compare_periods",
                """{"currency": "INR", "view": "spent", "period_a": "1 Dec – 23 Dec", "total_a": "₹41,120",
                   "period_b": "1 Nov – 30 Nov", "total_b": "₹52,880", "change": "₹11,760 less (22%)",
                   "days_a": 23, "days_b": 30}""",
            ),
        ),
    )
}

@ValoPreviews
@Composable
private fun MoneyCardsPreview() {
    PreviewCards(
        listOf(
            preview(
                "get_safe_to_spend",
                """{"currency": "INR", "per_day": "₹1,240", "available_until_payday": "₹11,160", "days_left": 9,
                   "payday": "1 Jan", "held": "₹30,350", "card_bills": "₹16,800", "other_bills": "₹2,390"}""",
            ),
            preview(
                "get_owed",
                """{"currency": "INR", "total_owed": "₹34,250", "accounts": [
                     {"name": "Saffron Card", "owed": "₹24,300", "bill_unpaid": "₹16,800", "bill_due_date": "28 Dec"},
                     {"name": "Nimbus Card", "owed": "₹9,950", "bill_unpaid": "₹9,950", "bill_due_date": "20 Dec",
                      "bill_overdue": true}]}""",
            ),
        ),
    )
}

/** A euro home currency with rupee amounts and no rate (#243 QA-06): what was left out is on the card. */
@ValoPreviews
@Composable
private fun NotConvertedCardsPreview() {
    PreviewCards(
        listOf(
            preview(
                "get_total_spend",
                """{"currency": "EUR", "view": "spent", "period": "1 Dec – 11 Dec", "total": "€1,240",
                   "transaction_count": 12, "not_converted": "₹8,500", "coverage_pct": 58}""",
            ),
            preview(
                "get_owed",
                """{"currency": "EUR", "total_owed": "€320", "not_converted": "₹12,150", "accounts": [
                     {"name": "Kestrel Card", "owed": "€320"},
                     {"name": "Zenora Card", "owed": "₹12,150", "not_converted": "₹12,150"}]}""",
            ),
        ),
    )
}

private const val PREVIEW_WIDTH = 340
