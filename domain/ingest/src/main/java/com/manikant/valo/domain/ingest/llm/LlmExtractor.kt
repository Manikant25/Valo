package com.manikant.valo.domain.ingest.llm

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.TxnKind

/**
 * The model's answer for one message, field for field the S1 extraction schema
 * (`evals/spikes/prompts/extraction_schema.json`): values are copied as printed, never computed.
 * Amounts and the date stay text here; [LlmExtractionReader] turns them into integer
 * [com.manikant.valo.core.common.money.Money] and a date, the way the S1 normaliser did.
 */
data class LlmExtraction(
    val isTxn: Boolean,
    val kind: TxnKind?,
    /** As printed, digits with any commas and decimal point: `"1,41,989.09"`. */
    val amount: String?,
    val direction: Direction?,
    val accountLast4: String?,
    val merchant: String?,
    val refNo: String?,
    /** As printed; a bill, outstanding or due amount is not a balance. */
    val balance: String?,
    /** As printed, without the time: `"07-Mar-26"`. */
    val date: String?,
)

/** A verified message from the same sender and its answer, shown to the model as a few-shot example (PROJECT §8). */
data class ExtractionExample(val text: String, val answer: LlmExtraction)

data class ExtractionRequest(
    val message: RawMessage,
    /** Up to a few verified examples from the same sender header, newest first. */
    val examples: List<ExtractionExample>,
)

/**
 * Reads the fields of a message no template matches. The on-device implementation (LiteRT-LM,
 * grammar-constrained to the S1 schema) lands with the `:ai:llm` module after Gate G1; until then
 * the pipeline runs without one and sends those messages to review.
 */
fun interface LlmExtractor {
    /** `null` when the model gave no usable answer (timeout, invalid JSON). */
    suspend fun extract(request: ExtractionRequest): LlmExtraction?
}
