package com.manikant.valo.feature.debug.impl.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.MessageOrigin
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.review.ReviewReason
import com.manikant.valo.feature.debug.impl.R

// Plain-words labels for the pipeline's enums. Each `when` is exhaustive, so a new value fails
// the build here instead of showing a raw name.

@Composable
@ReadOnlyComposable
internal fun activityText(activity: Activity): String = when (activity.kind) {
    ActivityKind.RESTORING -> stringResource(R.string.debug_activity_restoring)
    ActivityKind.LOADING_PERSONA -> stringResource(R.string.debug_activity_loading, activity.count)
    ActivityKind.READING_INBOX -> stringResource(R.string.debug_activity_reading, activity.count)
    ActivityKind.PROCESSING -> stringResource(R.string.debug_activity_processing, activity.count)
    ActivityKind.REBUILDING -> stringResource(R.string.debug_activity_rebuilding)
    ActivityKind.IMPORTING -> stringResource(R.string.debug_activity_importing)
    ActivityKind.CLEARING -> stringResource(R.string.debug_activity_clearing)
}

@StringRes
internal fun MessageOutcome.label(): Int = when (this) {
    MessageOutcome.ACCEPTED -> R.string.debug_outcome_accepted
    MessageOutcome.NOTICE -> R.string.debug_outcome_notice
    MessageOutcome.NEEDS_REVIEW -> R.string.debug_outcome_review
    MessageOutcome.CONFIRMED -> R.string.debug_outcome_confirmed
    MessageOutcome.DISMISSED -> R.string.debug_outcome_dismissed
    MessageOutcome.DROPPED -> R.string.debug_outcome_dropped
    MessageOutcome.DUPLICATE -> R.string.debug_outcome_duplicate
}

@StringRes
internal fun MessageClass?.label(): Int = when (this) {
    null -> R.string.debug_none
    MessageClass.TRANSACTION -> R.string.debug_class_transaction
    MessageClass.OTP -> R.string.debug_class_otp
    MessageClass.PROMO -> R.string.debug_class_promo
    MessageClass.STATEMENT_GENERATED -> R.string.debug_class_statement
    MessageClass.MANDATE -> R.string.debug_class_mandate
    MessageClass.BALANCE_INFO -> R.string.debug_class_balance
    MessageClass.COLLECT_REQUEST -> R.string.debug_class_collect
    MessageClass.SCAM -> R.string.debug_class_scam
    MessageClass.OTHER -> R.string.debug_class_other
}

@StringRes
internal fun MessageOrigin.label(): Int = when (this) {
    MessageOrigin.FIXTURE -> R.string.debug_origin_fixture
    MessageOrigin.BACKFILL -> R.string.debug_origin_backfill
    MessageOrigin.LIVE -> R.string.debug_origin_live
}

@StringRes
internal fun SourceType.label(): Int = when (this) {
    SourceType.SMS -> R.string.debug_source_sms
    SourceType.NOTIFICATION -> R.string.debug_source_notification
    SourceType.STATEMENT -> R.string.debug_source_statement
    SourceType.SHARE -> R.string.debug_source_share
    SourceType.QUICK_ADD -> R.string.debug_source_quick_add
}

@StringRes
internal fun ParsedBy.label(): Int = when (this) {
    ParsedBy.TEMPLATE -> R.string.debug_parser_template
    ParsedBy.LEARNED_TEMPLATE -> R.string.debug_parser_learned
    ParsedBy.LLM -> R.string.debug_parser_llm
    ParsedBy.STATEMENT -> R.string.debug_parser_statement
    ParsedBy.USER -> R.string.debug_parser_user
}
