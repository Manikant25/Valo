package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.ui.money.AmountText
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// A-02's "Seen in" and "Linked" lines, and the dates it writes.

@Composable
internal fun SeenInLine(seen: SeenIn) {
    val text = when (seen.type) {
        SourceType.SMS -> seen.sender?.let { stringResource(R.string.activity_seen_sms_from, it) }
            ?: stringResource(R.string.activity_seen_sms)

        SourceType.NOTIFICATION -> seen.sender?.let { stringResource(R.string.activity_seen_notification_from, it) }
            ?: stringResource(R.string.activity_seen_notification)

        SourceType.STATEMENT -> if (seen.statementFrom != null && seen.statementTo != null) {
            val from = shortDate(seen.statementFrom)
            stringResource(R.string.activity_seen_statement_period, from, shortDate(seen.statementTo))
        } else {
            stringResource(R.string.activity_seen_statement)
        }

        SourceType.SHARE -> stringResource(R.string.activity_seen_share)

        SourceType.QUICK_ADD -> stringResource(R.string.activity_seen_quick_add)
    }
    Text("• $text", style = ValoTheme.typography.bodyMd, modifier = Modifier.testTag(ACTIVITY_DETAIL_SEEN_TEST_TAG))
}

@Composable
internal fun LinkLine(link: LinkedItem, onOpen: (String) -> Unit) {
    val relation = stringResource(
        when (link.type) {
            LinkType.REFUND_OF ->
                if (link.outgoing) R.string.activity_link_refund_of else R.string.activity_link_refunded_by

            LinkType.REVERSAL_OF ->
                if (link.outgoing) R.string.activity_link_reverses else R.string.activity_link_reversed_by

            LinkType.BILL_PAYMENT_FOR_CYCLE -> R.string.activity_link_pays_bill

            LinkType.TRANSFER_PAIR -> R.string.activity_link_transfer_pair
        },
    )
    val what = listOfNotNull(link.title, link.date?.let { shortDate(it) }).joinToString(" · ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ValoTheme.spacing.minTouchTarget)
            .then(link.otherId?.let { id -> Modifier.clickable { onOpen(id) } } ?: Modifier)
            .testTag(ACTIVITY_DETAIL_LINK_TEST_TAG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Column(Modifier.weight(1f)) {
            Text(relation, style = ValoTheme.typography.bodyMd)
            if (what.isNotEmpty()) {
                Text(what, style = ValoTheme.typography.caption, color = ValoTheme.colors.content.tertiary)
            }
        }
        link.amount?.let { AmountText(it, style = ValoTheme.typography.amountSm) }
    }
}

@Composable
internal fun longDate(date: LocalDate): String = date.toJavaLocalDate().format(
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0]),
)

@Composable
internal fun shortDate(date: LocalDate): String =
    date.toJavaLocalDate().format(DateTimeFormatter.ofPattern("d MMM", LocalConfiguration.current.locales[0]))
