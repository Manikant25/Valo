package com.manikant.valo.feature.debug.impl.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.MessageTrace
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnSource
import com.manikant.valo.feature.debug.impl.ui.WHILE_SUBSCRIBED
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** One source of the transaction; [messageId] when it is a message this session traced. */
internal data class SourceRow(val source: TxnSource, val messageId: String?)

/** A link from or to the transaction, with what is at its other end. */
internal data class LinkRow(
    val type: LinkType,
    /** The link starts at this message's transaction. */
    val outgoing: Boolean,
    val other: Transaction?,
    val otherInstrument: String?,
    /** A message behind [other], to follow the link to. */
    val otherMessageId: String?,
    /** For a bill payment: the card cycle it pays. */
    val cycle: CardCycle?,
)

/** The transaction a message became, as the ledger holds it. */
internal data class TransactionView(
    val transaction: Transaction,
    val instrument: String?,
    val merchant: String?,
    val sources: List<SourceRow>,
    val links: List<LinkRow>,
)

internal data class MessageDetailUiState(
    /** `null` when the message is gone (after clearing or a new load). */
    val trace: MessageTrace? = null,
    val transaction: TransactionView? = null,
)

/** One message: raw text → classification → parsed fields → its transaction → sources and links. */
internal class MessageDetailViewModel(private val messageId: String, repository: PipelineRepository) : ViewModel() {

    val uiState: StateFlow<MessageDetailUiState> = repository.state.map { it.detail(messageId) }
        .stateIn(viewModelScope, WHILE_SUBSCRIBED, repository.state.value.detail(messageId))
}

internal fun PipelineState.detail(messageId: String): MessageDetailUiState {
    val trace = message(messageId) ?: return MessageDetailUiState()
    val traced = messages.mapTo(HashSet()) { it.message.id }
    return MessageDetailUiState(trace, ledger.transactionForSource(messageId)?.let { ledger.view(it, traced) })
}

private fun LedgerView.view(transaction: Transaction, traced: Set<String>): TransactionView {
    val links = linksOf(transaction.id).map { link ->
        val outgoing = link.fromId == transaction.id
        val otherId = if (outgoing) link.toId else link.fromId
        val other = transaction(otherId)
        LinkRow(
            type = link.linkType,
            outgoing = outgoing,
            other = other,
            otherInstrument = other?.let { instrument(it.instrumentId)?.label },
            otherMessageId = other?.let { sourcesOf(it.id).firstOrNull { source -> source.rawRef in traced }?.rawRef },
            cycle = cycle(otherId),
        )
    }
    return TransactionView(
        transaction = transaction,
        instrument = instrument(transaction.instrumentId)?.label,
        merchant = merchantNames[transaction.id],
        sources = sourcesOf(transaction.id).map { SourceRow(it, it.rawRef.takeIf(traced::contains)) },
        links = links,
    )
}
