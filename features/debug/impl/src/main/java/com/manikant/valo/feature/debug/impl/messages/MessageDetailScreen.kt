package com.manikant.valo.feature.debug.impl.messages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.data.pipeline.MessageTrace
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.domain.ingest.MessageNotice
import com.manikant.valo.domain.ledger.key
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.AmountLine
import com.manikant.valo.feature.debug.impl.ui.DebugScaffold
import com.manikant.valo.feature.debug.impl.ui.Field
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Section
import com.manikant.valo.feature.debug.impl.ui.amountKind
import com.manikant.valo.feature.debug.impl.ui.categoryName
import com.manikant.valo.feature.debug.impl.ui.display
import com.manikant.valo.feature.debug.impl.ui.label

@Composable
internal fun MessageDetailScreen(state: MessageDetailUiState, onMessage: (String) -> Unit, onBack: () -> Unit) {
    DebugScaffold(stringResource(R.string.debug_message_title), onBack) {
        val trace = state.trace
        if (trace == null) {
            item { Note(stringResource(R.string.debug_message_gone)) }
            return@DebugScaffold
        }
        item { RawSection(trace) }
        item { ClassificationSection(trace) }
        item { ParsedSection(trace) }
        trace.notice?.let { notice -> item { NoticeSection(notice) } }
        item { TransactionSection(state.transaction) }
        state.transaction?.let { view ->
            item { SourcesSection(view, onMessage) }
            item { LinksSection(view, onMessage) }
        }
    }
}

@Composable
private fun RawSection(trace: MessageTrace) {
    val message = trace.message
    Section(stringResource(R.string.debug_message_raw)) {
        Field(stringResource(R.string.debug_field_sender), message.sender)
        Field(stringResource(R.string.debug_field_received), message.receivedAt.display())
        Field(stringResource(R.string.debug_field_source), stringResource(message.sourceType.label()))
        Field(stringResource(R.string.debug_field_origin), stringResource(trace.origin.label()))
        Text(message.body, style = ValoTheme.typography.bodyLg, modifier = Modifier.padding(top = ValoTheme.spacing.sm))
    }
}

@Composable
private fun ClassificationSection(trace: MessageTrace) {
    val classification = trace.classification
    Section(stringResource(R.string.debug_message_classification)) {
        Field(stringResource(R.string.debug_field_class), stringResource(trace.messageClass.label()))
        Field(stringResource(R.string.debug_field_rule), classification?.rule)
        Field(stringResource(R.string.debug_field_payment_outcome), classification?.outcome?.name?.lowercase())
        Field(stringResource(R.string.debug_field_outcome), stringResource(trace.outcome.label()))
        if (classification?.certain == false) Note(stringResource(R.string.debug_message_uncertain))
    }
}

@Composable
private fun ParsedSection(trace: MessageTrace) {
    Section(stringResource(R.string.debug_message_parsed)) {
        val extraction = trace.extraction
        if (extraction == null) {
            Note(stringResource(R.string.debug_message_not_parsed))
        } else {
            ExtractionFields(extraction)
        }
        trace.reviewReasons.forEach { Note("• " + stringResource(it.label())) }
    }
}

@Composable
internal fun ExtractionFields(extraction: ExtractedTransaction) {
    Field(stringResource(R.string.debug_field_parser), stringResource(extraction.parsedBy.label()))
    AmountLine(stringResource(R.string.debug_field_amount), extraction.amount)
    Field(stringResource(R.string.debug_field_direction), stringResource(extraction.direction.label()))
    Field(stringResource(R.string.debug_field_kind), stringResource(extraction.kind.label()))
    Field(stringResource(R.string.debug_field_last4), extraction.accountLast4)
    Field(stringResource(R.string.debug_field_merchant), extraction.merchant)
    Field(stringResource(R.string.debug_field_reference), extraction.refNo)
    extraction.balance?.let { AmountLine(stringResource(R.string.debug_field_balance), it) }
    Field(stringResource(R.string.debug_field_date), extraction.date?.display())
    Field(stringResource(R.string.debug_field_confidence), "${(extraction.confidence * PERCENT).toInt()}%")
}

@Composable
private fun NoticeSection(notice: MessageNotice) {
    Section(stringResource(R.string.debug_message_notice)) {
        when (notice) {
            is MessageNotice.CardStatement -> {
                Field(stringResource(R.string.debug_field_last4), notice.cardLast4)
                Field(stringResource(R.string.debug_field_statement_date), notice.statementDate.display())
                AmountLine(stringResource(R.string.debug_field_total_due), notice.totalDue)
                AmountLine(stringResource(R.string.debug_field_min_due), notice.minDue)
                Field(stringResource(R.string.debug_field_due_date), notice.dueDate.display())
            }

            is MessageNotice.UpcomingMandateDebit -> {
                AmountLine(stringResource(R.string.debug_field_amount), notice.amount)
                Field(stringResource(R.string.debug_field_merchant), notice.payee)
                Field(stringResource(R.string.debug_field_last4), notice.accountLast4)
                Field(stringResource(R.string.debug_field_debit_on), notice.debitOn.display())
            }
        }
    }
}

@Composable
private fun TransactionSection(view: TransactionView?) {
    Section(stringResource(R.string.debug_message_transaction)) {
        if (view == null) {
            Note(stringResource(R.string.debug_message_no_transaction))
            return@Section
        }
        val txn = view.transaction
        AmountLine(stringResource(R.string.debug_field_amount), txn.amount, kind = txn.amountKind())
        Field(stringResource(R.string.debug_field_kind), stringResource(txn.kind.label()))
        Field(stringResource(R.string.debug_field_instrument), view.instrument)
        Field(stringResource(R.string.debug_field_when), txn.occurredAt.display())
        Field(stringResource(R.string.debug_field_merchant), view.merchant ?: txn.counterparty)
        Field(stringResource(R.string.debug_field_category), categoryName(txn.categoryId))
        Field(stringResource(R.string.debug_field_reference), txn.refNo)
        txn.balanceAfter?.let { AmountLine(stringResource(R.string.debug_field_balance), it) }
        Field(stringResource(R.string.debug_field_confidence), "${(txn.confidence * PERCENT).toInt()}%")
        Field(stringResource(R.string.debug_field_id), txn.id)
    }
}

@Composable
private fun SourcesSection(view: TransactionView, onMessage: (String) -> Unit) {
    Section(stringResource(R.string.debug_message_sources, view.sources.size)) {
        view.sources.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = ValoTheme.colors.border.subtle)
            val text = "${stringResource(
                row.source.sourceType.label(),
            )} · ${stringResource(row.source.parsedBy.label())}"
            Column(Modifier.clickableIf(row.messageId) { onMessage(it) }) {
                Text(text, style = ValoTheme.typography.bodyMd)
                Note(row.source.rawRef)
            }
        }
    }
}

@Composable
private fun LinksSection(view: TransactionView, onMessage: (String) -> Unit) {
    Section(stringResource(R.string.debug_message_links, view.links.size)) {
        if (view.links.isEmpty()) Note(stringResource(R.string.debug_message_no_links))
        view.links.forEachIndexed { index, link ->
            if (index > 0) HorizontalDivider(color = ValoTheme.colors.border.subtle)
            Column(Modifier.clickableIf(link.otherMessageId) { onMessage(it) }) {
                Text(stringResource(link.type.label(link.outgoing)), style = ValoTheme.typography.titleSm)
                link.other?.let { other ->
                    AmountLine(
                        "${other.occurredAt.display()} · ${link.otherInstrument.orEmpty()}",
                        other.amount,
                        kind = other.amountKind(),
                    )
                }
                link.cycle?.let { cycle ->
                    Note(
                        stringResource(
                            R.string.debug_message_cycle,
                            cycle.statementDate.display(),
                            cycle.dueDate.display(),
                        ),
                    )
                    cycle.totalDue?.let { AmountLine(stringResource(R.string.debug_field_total_due), it) }
                    AmountLine(stringResource(R.string.debug_field_paid), cycle.paid, kind = AmountKind.Neutral)
                    Note(cycle.key)
                }
            }
        }
    }
}

/** Clickable only when there is a message to open. */
private fun Modifier.clickableIf(messageId: String?, onClick: (String) -> Unit): Modifier =
    if (messageId == null) fillMaxWidth() else fillMaxWidth().clickable { onClick(messageId) }

private const val PERCENT = 100
