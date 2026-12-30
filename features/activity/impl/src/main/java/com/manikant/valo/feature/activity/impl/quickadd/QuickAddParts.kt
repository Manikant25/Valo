package com.manikant.valo.feature.activity.impl.quickadd

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.data.quickadd.QuickAddDraft
import com.manikant.valo.core.data.quickadd.VoiceFailure
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.motion.pressScale
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.core.ui.money.ChannelChip
import com.manikant.valo.core.ui.money.MoneyChannel
import com.manikant.valo.feature.activity.impl.DateField
import com.manikant.valo.feature.activity.impl.R
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import java.time.format.DateTimeFormatter
import com.manikant.valo.core.designsystem.R as DesignR

@Composable
internal fun SentenceField(state: QuickAddUiState, actions: QuickAddActions) {
    val listening = state.voice != VoiceStatus.IDLE
    OutlinedTextField(
        value = state.text,
        onValueChange = actions.onTextChange,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(QUICK_ADD_FIELD_TEST_TAG),
        label = { Text(stringResource(R.string.quick_add_field_label)) },
        trailingIcon = { MicButton(listening, actions.onMicTap) },
        supportingText = {
            Text(
                when (state.voice) {
                    VoiceStatus.IDLE -> stringResource(R.string.quick_add_on_device)
                    VoiceStatus.LISTENING -> stringResource(R.string.quick_add_listening)
                    VoiceStatus.HEARING -> stringResource(R.string.quick_add_hearing)
                },
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        },
        minLines = 2,
        maxLines = FIELD_MAX_LINES,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
}

/** The mic: a quiet icon when off, a bronze disc while listening. */
@Composable
private fun MicButton(listening: Boolean, onClick: () -> Unit) {
    val icon = painterResource(DesignR.drawable.ic_valo_mic)
    val colors = ValoTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val modifier = Modifier
        .pressScale(interactionSource)
        .testTag(QUICK_ADD_MIC_TEST_TAG)
    if (listening) {
        FilledIconButton(
            onClick = onClick,
            modifier = modifier,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = colors.accent.fill,
                contentColor = colors.accent.onFill,
            ),
            interactionSource = interactionSource,
        ) {
            Icon(icon, stringResource(R.string.quick_add_stop_listening))
        }
    } else {
        IconButton(
            onClick = onClick,
            modifier = modifier,
            colors = IconButtonDefaults.iconButtonColors(contentColor = colors.content.secondary),
            interactionSource = interactionSource,
        ) {
            Icon(icon, stringResource(R.string.quick_add_speak))
        }
    }
}

@Composable
internal fun VoiceProblemBanner(problem: VoiceFailure, actions: QuickAddActions) {
    val tryAgain = stringResource(R.string.quick_add_try_again)
    when (problem) {
        VoiceFailure.NO_RECOGNIZER -> Banner(
            title = stringResource(R.string.quick_add_no_recognizer_title),
            message = stringResource(R.string.quick_add_no_recognizer),
            tone = StatusTone.Info,
        )

        VoiceFailure.PERMISSION_DENIED -> Banner(
            message = stringResource(R.string.quick_add_mic_denied),
            tone = StatusTone.Caution,
            actionLabel = stringResource(R.string.quick_add_open_settings),
            onAction = actions.onOpenSettings,
        )

        VoiceFailure.LANGUAGE_UNAVAILABLE -> Banner(
            message = stringResource(R.string.quick_add_language_unavailable),
            tone = StatusTone.Info,
        )

        VoiceFailure.MODEL_DOWNLOADING -> Banner(
            message = stringResource(R.string.quick_add_model_downloading),
            tone = StatusTone.Info,
            actionLabel = tryAgain,
            onAction = actions.onMicTap,
        )

        VoiceFailure.NO_MATCH -> Banner(
            message = stringResource(R.string.quick_add_not_heard),
            tone = StatusTone.Info,
            actionLabel = tryAgain,
            onAction = actions.onMicTap,
        )

        VoiceFailure.BUSY -> Banner(
            message = stringResource(R.string.quick_add_busy),
            tone = StatusTone.Caution,
            actionLabel = tryAgain,
            onAction = actions.onMicTap,
        )

        VoiceFailure.OTHER -> Banner(
            message = stringResource(R.string.quick_add_failed),
            tone = StatusTone.Caution,
            actionLabel = tryAgain,
            onAction = actions.onMicTap,
        )
    }
}

/** Where the entry goes: cash unless the sentence said how it was paid. */
@Composable
private fun SaveHint(draft: QuickAddDraft) {
    Text(
        stringResource(
            if (draft.paidWith == null || draft.paidWith == InstrumentType.CASH) {
                R.string.quick_add_save_hint
            } else {
                R.string.quick_add_save_hint_other
            },
        ),
        style = ValoTheme.typography.caption,
        color = ValoTheme.colors.content.secondary,
    )
}

/** The confirm step: what was read, for the user to check, and Save to put it in the ledger. */
@Composable
internal fun DraftCard(
    draft: QuickAddDraft,
    saving: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = PREVIEW_TODAY,
    picked: LocalDate? = null,
    onDate: (LocalDate) -> Unit = {},
) {
    val transaction = draft.transaction
    val credit = transaction.direction == Direction.CREDIT
    ValoCard(modifier.testTag(QUICK_ADD_DRAFT_TEST_TAG)) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
            Text(stringResource(R.string.quick_add_check_title), style = ValoTheme.typography.titleSm)
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs)) {
                AmountText(
                    amount = transaction.amount,
                    kind = if (credit) AmountKind.Credit else AmountKind.Debit,
                    style = ValoTheme.typography.amountLg,
                )
                Text(
                    stringResource(if (credit) R.string.quick_add_money_in else R.string.quick_add_money_out),
                    style = ValoTheme.typography.bodyMd,
                    color = ValoTheme.colors.content.secondary,
                )
            }
            draft.counterparty?.let {
                DraftRow(stringResource(if (credit) R.string.quick_add_from else R.string.quick_add_to)) {
                    Text(it, style = ValoTheme.typography.bodyMd)
                }
            }
            draft.purpose?.let {
                DraftRow(stringResource(R.string.quick_add_for)) { Text(it, style = ValoTheme.typography.bodyMd) }
            }
            draft.paidWith?.let {
                DraftRow(stringResource(R.string.quick_add_paid_with)) { ChannelChip(it.moneyChannel) }
            }
            // When it happened: the day the sentence named, else today, and the user can change it.
            DateField(
                date = picked ?: transaction.date ?: today,
                onDate = onDate,
                label = stringResource(R.string.quick_add_when),
                latest = today,
                modifier = Modifier.fillMaxWidth(),
            )
            if (draft.needsCheck) {
                Text(
                    stringResource(R.string.quick_add_guessed),
                    style = ValoTheme.typography.bodyMd,
                    color = ValoTheme.colors.status.caution,
                )
            }
            SaveHint(draft)
            ValoButton(
                onClick = onSave,
                enabled = !saving,
                modifier = Modifier.fillMaxWidth().testTag(QUICK_ADD_SAVE_TEST_TAG),
            ) { Text(stringResource(R.string.quick_add_save)) }
        }
    }
}

@Composable
private fun DraftRow(label: String, value: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
        value()
    }
}

/** Why Valo wants the microphone, before the system asks: Continue opens the system prompt. */
@Composable
internal fun MicRationale(actions: QuickAddActions) {
    ValoCard(Modifier.testTag(QUICK_ADD_RATIONALE_TEST_TAG)) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
            Text(stringResource(R.string.quick_add_mic_title), style = ValoTheme.typography.titleSm)
            Text(
                stringResource(R.string.quick_add_mic_body),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
                ValoButton(onClick = actions.onMicContinue, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.quick_add_mic_continue))
                }
                ValoOutlinedButton(onClick = actions.onMicNotNow, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.quick_add_mic_not_now))
                }
            }
        }
    }
}

private val InstrumentType.moneyChannel: MoneyChannel
    get() = when (this) {
        InstrumentType.CREDIT_CARD -> MoneyChannel.Card
        InstrumentType.BNPL -> MoneyChannel.Bnpl
        InstrumentType.DEBIT_CARD -> MoneyChannel.Debit
        InstrumentType.UPI_LITE, InstrumentType.WALLET -> MoneyChannel.Wallet
        InstrumentType.CASH -> MoneyChannel.Cash
        InstrumentType.BANK_ACCOUNT, InstrumentType.UPI_HANDLE -> MoneyChannel.Upi
    }

/** "24 Dec 2026" in the user's language. */

internal fun micAllowed(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

internal fun appSettings(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

private const val FIELD_MAX_LINES = 4
