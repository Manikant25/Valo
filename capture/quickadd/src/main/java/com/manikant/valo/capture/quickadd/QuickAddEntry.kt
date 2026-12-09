package com.manikant.valo.capture.quickadd

import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.RawMessage

/**
 * One quick-add sentence, read. The [message] goes through the same ingest path as an SMS (so the
 * id deduplicates a double tap); the [draft] is what the confirm sheet shows for the user to fix.
 */
data class QuickAddEntry(
    /** `sourceType = QUICK_ADD`, `sender = "user"`, the text as typed. */
    val message: RawMessage,
    /** `parsedBy = USER`; `merchant` is the person or shop, when named. */
    val draft: ExtractedTransaction,
    /** Who the money went to or came from: "Raju" in "gave 500 to Raju". */
    val counterparty: String?,
    /** What it was for: "milk" in "for milk", "rent" in "paid 1,200 rent". */
    val purpose: String?,
    /** How it was paid, when said: "cash" → [InstrumentType.CASH], "upi" → [InstrumentType.UPI_HANDLE]. */
    val paidWith: InstrumentType?,
)
