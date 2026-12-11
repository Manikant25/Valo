package com.manikant.valo.core.ui.money

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.R

/**
 * A payment channel, and optionally which card or account (APP_SPEC §10.7): the channel's icon in
 * its `channel.*` colour, a [label] (the issuer, or the channel's own name), and the last four
 * digits. Screen readers hear "Credit card, Kestrel, ending 8148".
 */
@Composable
fun ChannelChip(
    channel: MoneyChannel,
    modifier: Modifier = Modifier,
    label: String = stringResource(channel.label),
    last4: String? = null,
) {
    val channelName = stringResource(channel.label)
    val description = buildList {
        add(channelName)
        if (label != channelName) add(label)
        if (last4 != null) add(stringResource(R.string.channel_ending, last4))
    }.joinToString(", ")
    Row(
        modifier = modifier
            .clearAndSetSemantics { contentDescription = description }
            .background(ValoTheme.colors.surface.quiet, ValoTheme.shapes.chip)
            .padding(horizontal = ValoTheme.spacing.sm, vertical = ValoTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        Icon(
            painter = painterResource(channel.icon),
            contentDescription = null,
            tint = channel.color,
            modifier = Modifier.size(ICON_SIZE),
        )
        Text(
            text = if (last4 == null) label else "$label ••$last4",
            style = ValoTheme.typography.labelSm,
            color = ValoTheme.colors.content.primary,
        )
    }
}

private val ICON_SIZE = 16.dp

@ValoPreviews
@Composable
private fun ChannelChipPreview() {
    ValoPreviewTheme {
        Column(
            modifier = Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            MoneyChannel.entries.forEach { ChannelChip(it) }
            ChannelChip(MoneyChannel.Card, label = "Kestrel", last4 = "8148")
            ChannelChip(MoneyChannel.Bnpl, label = "Lumen Later")
        }
    }
}
