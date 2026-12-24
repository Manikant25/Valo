package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * The shape every onboarding screen shares: a heading and optional body at the top, the screen's
 * own content scrolling below, and its buttons pinned at the bottom (primary first, full width).
 */
@Composable
internal fun StepLayout(
    title: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
    body: String? = null,
    primaryEnabled: Boolean = true,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    hero: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Column(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            if (hero != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { hero() }
            }
            Text(
                text = title,
                modifier = Modifier.semantics { heading() },
                style = ValoTheme.typography.headlineSm,
                textAlign = if (hero != null) TextAlign.Center else TextAlign.Start,
            )
            if (body != null) {
                Text(body, style = ValoTheme.typography.bodyLg, color = ValoTheme.colors.content.secondary)
            }
            content()
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ValoButton(onClick = onPrimary, enabled = primaryEnabled, modifier = Modifier.fillMaxWidth()) {
                Text(primaryLabel)
            }
            if (secondaryLabel != null && onSecondary != null) {
                TextButton(onClick = onSecondary, modifier = Modifier.fillMaxWidth()) { Text(secondaryLabel) }
            }
        }
    }
}

/** A small section heading inside a step. */
@Composable
internal fun SectionHeading(text: String) {
    Text(text, modifier = Modifier.semantics { heading() }, style = ValoTheme.typography.titleMd)
}

/** Secondary text. */
@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = ValoTheme.typography.bodyMd, color = ValoTheme.colors.content.secondary)
}

/** Chip answers: one per option, [selected] ones highlighted. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChipChoices(
    options: List<T>,
    selected: (T) -> Boolean,
    label: @Composable (T) -> String,
    onClick: (T) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        options.forEach { option ->
            FilterChip(selected = selected(option), onClick = { onClick(option) }, label = { Text(label(option)) })
        }
    }
}

/** A row with a title, a line of explanation and a switch; the whole row toggles. */
@Composable
internal fun SwitchRow(
    title: String,
    body: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            Text(title, style = ValoTheme.typography.titleSm)
            if (body != null) Note(body)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A bulleted line. */
@Composable
internal fun Bullet(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        Text("•", style = ValoTheme.typography.bodyLg)
        Text(text, style = ValoTheme.typography.bodyLg)
    }
}
