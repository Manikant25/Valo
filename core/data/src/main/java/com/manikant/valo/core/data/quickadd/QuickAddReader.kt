package com.manikant.valo.core.data.quickadd

import com.manikant.valo.capture.quickadd.QuickAddParser
import com.manikant.valo.core.data.money.HomeCurrencySource
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.RawMessage
import kotlinx.datetime.TimeZone
import kotlin.time.Clock

/**
 * One quick-add sentence, typed or said, read into what the confirm step shows. Nothing here is in
 * the ledger: the user checks it first.
 */
data class QuickAddDraft(
    /** `sourceType = QUICK_ADD`: the sentence as the user left it, for the ingest path. */
    val message: RawMessage,
    /** `parsedBy = USER`; the amount is in the home currency. */
    val transaction: ExtractedTransaction,
    /** Who the money went to or came from, when named. */
    val counterparty: String?,
    /** What it was for, when said. */
    val purpose: String?,
    /** How it was paid, when said ("cash"). */
    val paidWith: InstrumentType?,
) {
    /** Whether the reader had to guess (no verb, or more than one amount): the confirm step says so. */
    val needsCheck: Boolean get() = transaction.confidence < QuickAddParser.CONFIDENT
}

/** Reads quick-add sentences with fixed rules on the phone; the same reader serves typing and voice. */
fun interface QuickAddReader {
    /** `null` when [text] names no amount. */
    suspend fun read(text: String): QuickAddDraft?
}

/** [QuickAddParser] in the user's home currency, dated now in the phone's time zone. */
internal class ParserQuickAddReader(
    private val homeCurrency: HomeCurrencySource,
    private val clock: Clock = Clock.System,
    private val timeZone: () -> TimeZone = TimeZone::currentSystemDefault,
) : QuickAddReader {
    override suspend fun read(text: String): QuickAddDraft? {
        val entry = QuickAddParser(homeCurrency.homeCurrency()).parse(text, clock.now(), timeZone())
        return entry?.let {
            QuickAddDraft(it.message, it.draft, it.counterparty, it.purpose, it.paidWith)
        }
    }
}

/** Saves a quick-add the user checked into the ledger (A-04). */
fun interface QuickAddSaver {
    suspend fun save(draft: QuickAddDraft)
}

/** Through the pipeline: stored, rebuilt into the ledger, cash unless the sentence says otherwise. */
internal class PipelineQuickAddSaver(private val pipeline: PipelineRepository) : QuickAddSaver {
    override suspend fun save(draft: QuickAddDraft) = pipeline.addQuickAdd(draft.message, draft.transaction)
}
