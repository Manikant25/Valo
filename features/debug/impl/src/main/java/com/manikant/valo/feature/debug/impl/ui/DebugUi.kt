package com.manikant.valo.feature.debug.impl.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.feature.debug.impl.R

/** A developer screen: a top bar with a back arrow, a progress line while work runs, and a list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DebugScaffold(
    title: String,
    onBack: () -> Unit,
    activity: Activity? = null,
    content: LazyListScope.() -> Unit,
) {
    val colors = ValoTheme.colors
    Scaffold(
        containerColor = colors.background.canvas,
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(title, style = ValoTheme.typography.titleMd) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(painterResource(R.drawable.ic_debug_back), stringResource(R.string.debug_back))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.background.canvas,
                        titleContentColor = colors.content.primary,
                        navigationIconContentColor = colors.content.primary,
                    ),
                )
                ActivityLine(activity)
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background.canvas)
                .padding(padding),
            contentPadding = PaddingValues(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
            content = content,
        )
    }
}

/** What the pipeline is busy with, under the top bar. */
@Composable
private fun ActivityLine(activity: Activity?) {
    if (activity == null) return
    Column(Modifier.fillMaxWidth().padding(horizontal = ValoTheme.spacing.gutter)) {
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = ValoTheme.colors.accent.primary)
        Text(
            text = activityText(activity),
            style = ValoTheme.typography.caption,
            color = ValoTheme.colors.content.secondary,
            modifier = Modifier.padding(vertical = ValoTheme.spacing.xs),
        )
    }
}

/** A titled card. */
@Composable
internal fun Section(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    ValoCard(modifier.fillMaxWidth()) {
        Text(title, style = ValoTheme.typography.titleMd)
        Column(
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
        ) { content() }
    }
}

/** One label and its value on a line. */
@Composable
internal fun Field(label: String, value: String?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        Text(
            text = label,
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
            modifier = Modifier.weight(LABEL_WEIGHT),
        )
        Text(
            text = value ?: stringResource(R.string.debug_none),
            style = ValoTheme.typography.bodyMd,
            modifier = Modifier.weight(VALUE_WEIGHT),
        )
    }
}

/** A label, an amount, and when there is one, the expected amount with ✓ or ✗. */
@Composable
internal fun AmountLine(
    label: String,
    amount: Money,
    modifier: Modifier = Modifier,
    kind: AmountKind = AmountKind.Neutral,
    expected: Money? = null,
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = ValoTheme.typography.bodyMd,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        AmountText(amount, kind = kind)
        if (expected != null) {
            Check(ok = amount == expected)
            if (amount != expected) {
                AmountText(expected, style = ValoTheme.typography.amountSm, color = ValoTheme.colors.content.tertiary)
            }
        }
    }
}

/** ✓ in the positive colour, ✗ in the critical one. */
@Composable
internal fun Check(ok: Boolean, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(if (ok) R.string.debug_ok else R.string.debug_not_ok),
        style = ValoTheme.typography.labelLg,
        color = if (ok) ValoTheme.colors.status.positive else ValoTheme.colors.status.critical,
        modifier = modifier,
    )
}

/** A small rounded label, such as a message's class or outcome. */
@Composable
internal fun Tag(text: String, modifier: Modifier = Modifier, container: Color = ValoTheme.colors.surface.quiet) {
    Surface(modifier = modifier, shape = ValoTheme.shapes.chip, color = container) {
        Text(
            text = text,
            style = ValoTheme.typography.labelSm,
            modifier = Modifier.padding(horizontal = ValoTheme.spacing.sm, vertical = ValoTheme.spacing.xxs),
        )
    }
}

/** Secondary text in a card or a list. */
@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, style = ValoTheme.typography.caption, color = ValoTheme.colors.content.secondary, modifier = modifier)
}

private const val LABEL_WEIGHT = 0.4f
private const val VALUE_WEIGHT = 0.6f
