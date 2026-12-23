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

    /**
     * This capture with its message cut down to what the ledger still reads from the text once
     * the fields are extracted (the instrument words: "credit card", "A/c", the bank's name), so
     * it can be stored where the raw text may not be (PROJECT §6): the payee and every digit are
     * taken out. Reconciled, it gives the same ledger as the full message.
     */
    fun withoutText(): CapturedTransaction =
        copy(message = message.copy(body = MessageHints.instrumentText(message.body, extraction.merchant)))
}
