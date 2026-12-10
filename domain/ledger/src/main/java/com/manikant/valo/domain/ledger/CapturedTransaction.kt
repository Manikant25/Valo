package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.RawMessage

/** One extracted transaction together with the message it was read from: the ledger's input. */
data class CapturedTransaction(val message: RawMessage, val extraction: ExtractedTransaction) {
    init {
        require(extraction.rawMessageId == message.id) {
            "extraction ${extraction.rawMessageId} does not belong to message ${message.id}"
        }
    }
}
