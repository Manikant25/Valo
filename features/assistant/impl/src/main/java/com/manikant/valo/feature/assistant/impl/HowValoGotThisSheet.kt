package com.manikant.valo.feature.assistant.impl

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import com.manikant.valo.core.designsystem.component.ValoSheet
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * K-02 "How Valo got this": the steps behind an answer in plain language, with the period,
 * grouping and filters each used, and what it was based on. Raw tool calls and results appear only
 * in debuggable builds (APP_SPEC §8.3: no raw JSON in release builds).
 */
@OptIn(ExperimentalMaterial3Api::class) // ValoSheet's default sheet state.
@Composable
internal fun HowValoGotThisSheet(message: ChatMessage.FromValo, onDismiss: () -> Unit) {
    val debuggable = LocalContext.current.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    ValoSheet(onDismissRequest = onDismiss, title = stringResource(R.string.assistant_how)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            val steps = message.toolRuns.map(ToolStep::of)
            if (steps.isEmpty()) {
                Text(stringResource(R.string.assistant_how_none), style = ValoTheme.typography.bodyMd)
            }
            steps.forEachIndexed { index, step -> Step(index + 1, step, debuggable) }
        }
    }
}

@Composable
private fun Step(number: Int, step: ToolStep, debuggable: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        Text("$number. ${toolLabel(step.tool)}", style = ValoTheme.typography.titleSm)
        val details = listOfNotNull(
            step.period?.let { stringResource(R.string.assistant_how_period, it) },
            step.groupBy?.let { stringResource(R.string.assistant_how_grouped, it.replace('_', ' ')) },
            step.filter.takeIf { it.isNotEmpty() }?.let {
                stringResource(
                    R.string.assistant_how_filter,
                    it.joinToString(", ") { value ->
                        value.replace('_', ' ')
                    },
                )
            },
            step.unavailable,
            if (step.rejected) stringResource(R.string.assistant_how_rejected) else null,
        )
        details.forEach {
            Text(it, style = ValoTheme.typography.bodyMd, color = ValoTheme.colors.content.secondary)
        }
        if (debuggable) {
            Text(
                stringResource(R.string.assistant_how_raw),
                style = ValoTheme.typography.labelSm,
                color = ValoTheme.colors.content.tertiary,
            )
            Text(
                step.raw,
                style = ValoTheme.typography.caption.copy(fontFamily = FontFamily.Monospace),
                color = ValoTheme.colors.content.tertiary,
            )
        }
    }
}

@Composable
private fun toolLabel(tool: String): String {
    val id = TOOL_LABELS[tool] ?: return stringResource(R.string.assistant_how_tool_other, tool.replace('_', ' '))
    return stringResource(id)
}

private val TOOL_LABELS: Map<String, Int> = mapOf(
    "get_total_spend" to R.string.assistant_tool_get_total_spend,
    "compare_periods" to R.string.assistant_tool_compare_periods,
    "get_owed" to R.string.assistant_tool_get_owed,
    "get_upcoming_dues" to R.string.assistant_tool_get_upcoming_dues,
    "get_safe_to_spend" to R.string.assistant_tool_get_safe_to_spend,
    "explain_balance_change" to R.string.assistant_tool_explain_balance_change,
    "check_affordability" to R.string.assistant_tool_check_affordability,
    "get_goal_status" to R.string.assistant_tool_get_goal_status,
    "simulate_cut" to R.string.assistant_tool_simulate_cut,
    "get_recurring" to R.string.assistant_tool_get_recurring,
    "get_pending_refunds" to R.string.assistant_tool_get_pending_refunds,
    "get_avoidable_costs" to R.string.assistant_tool_get_avoidable_costs,
    "get_unexplained_outflows" to R.string.assistant_tool_get_unexplained_outflows,
    "list_transactions" to R.string.assistant_tool_list_transactions,
)
