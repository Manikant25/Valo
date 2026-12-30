package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.core.ui.money.ChannelChip
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * A-02 Transaction detail: the amount, who and what it was, when, on which account; where Valo saw
 * it (each source); what it is linked with; the rate behind an amount in another currency; then
 * "This number looks wrong" (captured), exclude or delete, restore. What the edit rule allows is
 * changed in place and saved at once: the name, note and kind, and a hand-added payment's amount
 * and date.
 */
@Composable
internal fun TransactionDetailPane(
    detail: TransactionDetail,
    actions: DetailActions,
    modifier: Modifier = Modifier,
    today: LocalDate = detail.row.date,
) {
    val row = detail.row
    // Opening a payment never lands in a field with the keyboard up: the list-detail layout moves
    // focus into the pane it shows, to its first focusable node, which is the pane itself, not the
    // name field.
    Column(
        modifier = modifier
            .focusable()
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(LocalBarsPadding.current)
            .padding(ValoTheme.spacing.gutter)
            .testTag(ACTIVITY_DETAIL_TEST_TAG),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
    ) {
        Header(row, today, actions.edit)
        Facts(detail, actions)
        detail.fx?.let { Fx(it, actions.onSetRate) }
        if (detail.seenIn.isNotEmpty()) {
            Section(R.string.activity_detail_seen_in) { detail.seenIn.forEach { SeenInLine(it) } }
        }
        if (detail.links.isNotEmpty()) {
            Section(R.string.activity_detail_linked) { detail.links.forEach { LinkLine(it, actions.onOpen) } }
        }
        detail.receiptPhotoId?.let { ReceiptPhotoThumbnail(it, actions.receiptImage, actions.onOpenReceiptPhoto) }
        Actions(row, actions)
    }
}

@Composable
private fun Header(row: ActivityRow, today: LocalDate, edit: EditActions) {
    fun save(change: RowChange.() -> RowChange) = edit.onSave(row.change().change())
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        InlineText(
            value = row.title.orEmpty(),
            label = stringResource(R.string.activity_edit_payee),
            onCommit = { save { copy(payee = it) } },
            style = ValoTheme.typography.titleMd,
            valid = { it.isNotBlank() },
            modifier = Modifier.testTag(ACTIVITY_EDIT_PAYEE_TEST_TAG),
        )
        if (row.manual) {
            // Added by hand: the amount and the day are the user's to change.
            InlineText(
                value = row.amount.plain(),
                label = stringResource(R.string.activity_edit_amount, row.amount.currency.code),
                onCommit = { text -> text.toMoney(row.amount)?.let { money -> save { copy(amount = money) } } },
                numeric = true,
                valid = { it.toMoney(row.amount) != null },
                filter = ::amountText,
                modifier = Modifier.testTag(ACTIVITY_EDIT_AMOUNT_TEST_TAG),
            )
            DateField(row.date, { day ->
                save { copy(date = day) }
            }, stringResource(R.string.activity_edit_date), today)
        } else {
            AmountText(
                amount = row.amount,
                kind = if (row.notCounted) AmountKind.Neutral else row.amountKind,
                style = ValoTheme.typography.amountLg,
            )
        }
        val status = listOfNotNull(
            stringResource(R.string.activity_excluded_badge).takeIf { row.excluded },
            stringResource(R.string.activity_corrected).takeIf { row.corrected },
            stringResource(R.string.activity_not_counted).takeIf { row.notCounted },
        )
        if (status.isNotEmpty()) {
            Text(
                status.joinToString(" · "),
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.tertiary,
            )
        }
    }
}

@Composable
private fun Facts(detail: TransactionDetail, actions: DetailActions) {
    val row = detail.row
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        if (row.taggable) {
            Fact(R.string.activity_detail_tag) {
                Text(
                    row.categoryId?.takeUnless { row.wantsTag }?.let { categoryName(it) }
                        ?: stringResource(R.string.activity_tag_prompt),
                    style = ValoTheme.typography.bodyMd,
                    color = ValoTheme.colors.accent.primary,
                    modifier = Modifier
                        .clickable(onClickLabel = stringResource(R.string.activity_tag_action), onClick = actions.onTag)
                        .testTag(ACTIVITY_DETAIL_TAG_TEST_TAG),
                )
            }
        } else if (row.categoryId != null) {
            Fact(R.string.activity_detail_category) { Value(categoryName(row.categoryId)) }
        }
        Text(
            stringResource(R.string.activity_detail_kind),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
        KindOptions(row) { kind -> actions.edit.onSave(row.change().copy(kind = kind)) }
        row.channel?.let { channel ->
            Fact(R.string.activity_detail_account) {
                ChannelChip(
                    channel,
                    label = row.instrumentLabel ?: row.channelLabel ?: stringResource(channel.label),
                    last4 = row.last4,
                )
            }
        }
        if (!row.manual) Fact(R.string.activity_detail_when) { Value("${longDate(row.date)}, ${timeLabel(row.time)}") }
        detail.refNo?.let { Fact(R.string.activity_detail_ref) { Value(it) } }
        InlineText(
            value = row.note.orEmpty(),
            label = stringResource(R.string.activity_edit_note),
            onCommit = { note -> actions.edit.onSave(row.change().copy(note = note)) },
            modifier = Modifier.testTag(ACTIVITY_EDIT_NOTE_TEST_TAG),
        )
    }
}

@Composable
private fun Fact(label: Int, value: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = ValoTheme.spacing.xxl),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Text(
            stringResource(label),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
            modifier = Modifier.weight(1f),
        )
        value()
    }
}

@Composable
private fun Value(text: String) {
    Text(text, style = ValoTheme.typography.bodyMd, color = ValoTheme.colors.content.primary)
}

/** "Charged €12.00 · ≈ ₹1,080 at 1 EUR = 90 INR on 12 Dec, from your card's bill", and Set a rate. */
@Composable
private fun Fx(fx: FxDetail, onSetRate: (String?) -> Unit) {
    ValoCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            Text(
                stringResource(R.string.activity_detail_fx),
                style = ValoTheme.typography.labelLg,
                color = ValoTheme.colors.content.secondary,
            )
            Fact(R.string.activity_detail_fx_charged) { AmountText(fx.charged, style = ValoTheme.typography.amountSm) }
            Fact(R.string.activity_detail_fx_home) {
                if (fx.home != null) {
                    AmountText(fx.home, style = ValoTheme.typography.amountSm)
                } else {
                    Value(stringResource(R.string.activity_no_rate))
                }
            }
            fx.rate?.let { RateLine(it, fx.source) }
            RateEditor(fx, onSetRate)
        }
    }
}

@Composable
private fun Section(title: Int, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        Text(
            stringResource(title),
            style = ValoTheme.typography.labelLg,
            color = ValoTheme.colors.content.secondary,
            modifier = Modifier.semantics { heading() },
        )
        content()
    }
}

@Composable
private fun Actions(row: ActivityRow, actions: DetailActions) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        if (!row.manual && !row.excluded) {
            if (row.corrected) {
                TextButton(onClick = actions.edit.onUndoCorrection) {
                    Text(stringResource(R.string.activity_undo_correction))
                }
            }
            ValoOutlinedButton(
                onClick = actions.onLooksWrong,
                modifier = Modifier.fillMaxWidth().testTag(ACTIVITY_WRONG_OPEN_TEST_TAG),
            ) { Text(stringResource(R.string.activity_wrong_open)) }
        }
        RemoveOrRestore(row, actions.edit)
    }
}

const val ACTIVITY_DETAIL_TEST_TAG = "activity_detail"
const val ACTIVITY_DETAIL_TAG_TEST_TAG = "activity_detail_tag"
const val ACTIVITY_DETAIL_SEEN_TEST_TAG = "activity_detail_seen"
const val ACTIVITY_DETAIL_LINK_TEST_TAG = "activity_detail_link"

@ValoPreviews
@Composable
private fun TransactionDetailPreview() {
    ValoPreviewTheme { TransactionDetailPane(checkNotNull(ActivityPreviewData.detail("t1")), DetailActions()) }
}
