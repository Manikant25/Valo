package com.manikant.valo.domain.ingest

import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.domain.ingest.review.ReviewItem
import com.manikant.valo.domain.ledger.CapturedTransaction

/** What the pipeline did with one message. */
sealed interface IngestResult {
    val message: RawMessage

    /** Read and validated: ready for the ledger's Reconciler. */
    data class Accepted(val captured: CapturedTransaction, val classification: Classification) : IngestResult {
        override val message: RawMessage get() = captured.message
    }

    /** A statement or AutoPay notice: no money moved, but the ledger can use what it says. */
    data class Notice(override val message: RawMessage, val notice: MessageNotice, val classification: Classification) :
        IngestResult

    /** Waiting for the user in the review queue. */
    data class NeedsReview(val item: ReviewItem, val classification: Classification) : IngestResult {
        override val message: RawMessage get() = item.message
    }

    /**
     * Not a transaction: an OTP, promo, statement or mandate message no template read, balance
     * info, a collect request, a scam ([isScam]: the app shows the fixed safety text) or other noise.
     */
    data class Dropped(override val message: RawMessage, val classification: Classification) : IngestResult {
        val isScam: Boolean get() = classification.messageClass == MessageClass.SCAM
    }

    /** A message id seen before (live and backfill overlap): never a second transaction. */
    data class Duplicate(override val message: RawMessage) : IngestResult
}
