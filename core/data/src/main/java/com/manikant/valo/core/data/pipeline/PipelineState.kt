package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.fixture.FixtureTruth
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.domain.engines.BalanceAnchor
import com.manikant.valo.domain.ingest.Classification
import com.manikant.valo.domain.ingest.MessageNotice
import com.manikant.valo.domain.ingest.review.ReviewItem
import com.manikant.valo.domain.ingest.review.ReviewReason
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.datetime.LocalDate

/** Everything the pipeline knows right now: the messages it saw, the ledger they built, what waits for the user. */
data class PipelineState(
    /** Every message the pipeline processed, newest first; a repeat appears again as [MessageOutcome.DUPLICATE]. */
    val messages: List<MessageTrace> = emptyList(),
    val ledger: LedgerView = LedgerView.EMPTY,
    /** Oldest message first. */
    val reviewQueue: List<ReviewItem> = emptyList(),
    val statements: List<ImportedStatement> = emptyList(),
    /** Card and BNPL balances from each account's first imported statement, for the Owed view. */
    val owedAnchors: List<BalanceAnchor> = emptyList(),
    /** The generator persona that was loaded, with its ground truth; `null` for real capture. */
    val fixture: FixtureTruth? = null,
    val activity: Activity? = null,
    /**
     * `true` after a restart: the ledger was read back from the database, but the messages that
     * built it weren't kept, so it is shown as stored until the next load or backfill rebuilds it.
     */
    val restored: Boolean = false,
    /** Live messages that arrived while a persona was loaded; they don't mix with synthetic data. */
    val liveSkipped: Int = 0,
    /** What the user decided about instruments, including the ones merged away or not theirs. */
    val instrumentChoices: List<InstrumentChoice> = emptyList(),
    /** What the user changed about transactions; [ledger] shows them applied. */
    val transactionEdits: List<TransactionEdit> = emptyList(),
    /** Transactions the user excluded, as captured, so they can be restored; [ledger] leaves them out. */
    val excludedTransactions: List<Transaction> = emptyList(),
    /** Messages no template read and the on-device model's progress on them. */
    val modelQueue: ModelQueue = ModelQueue(),
    /** The region packs the current messages were read with. */
    val regions: ActiveRegions = ActiveRegions.NONE,
) {
    /** The first trace of message [id]. */
    fun message(id: String): MessageTrace? = messages.lastOrNull { it.message.id == id }
}

/** One message and what the pipeline made of it. */
data class MessageTrace(
    val message: RawMessage,
    val outcome: MessageOutcome,
    /** `null` for a duplicate, which isn't classified again. */
    val classification: Classification?,
    /** What a parser read: the accepted reading, the proposal waiting for review, or the user's confirmed fields. */
    val extraction: ExtractedTransaction?,
    val reviewReasons: Set<ReviewReason> = emptySet(),
    val notice: MessageNotice? = null,
    val origin: MessageOrigin,
) {
    val messageClass: MessageClass? get() = classification?.messageClass
}

enum class MessageOutcome {
    /** Read and validated; it went to the ledger. */
    ACCEPTED,

    /** A statement or AutoPay notice: no money moved, but the ledger may use it (a card cycle). */
    NOTICE,

    /** Waiting in the review queue. */
    NEEDS_REVIEW,

    /** The user confirmed it from the review queue; it went to the ledger. */
    CONFIRMED,

    /** The user said no money moved. */
    DISMISSED,

    /** Noise (OTP, promo, balance info…) or a scam. */
    DROPPED,

    /** Seen before (live and backfill overlap): never a second transaction. */
    DUPLICATE,
}

/**
 * The on-device model's work: messages no template read wait for it (in the review queue too, so
 * the user can settle them by hand meanwhile).
 */
data class ModelQueue(
    /** Messages waiting for the model. */
    val waiting: Int = 0,
    /** The model is reading them now. */
    val running: Boolean = false,
    /** Messages the model answered (or failed to answer) since the process started. */
    val read: Int = 0,
    /** Of [read], answers taken from the stored answers rather than asked again. */
    val fromStore: Int = 0,
    /** Turns that ran out of time or gave no JSON. */
    val noAnswer: Int = 0,
    /** Wall-clock time of every turn the model actually ran, for the average. */
    val modelMillis: Long = 0,
    val modelTurns: Int = 0,
    val lastMillis: Long? = null,
) {
    /** Mean time per extraction the model ran, or `null` before the first one. */
    val averageMillis: Long? get() = if (modelTurns == 0) null else modelMillis / modelTurns
}

/** Where a message came from. */
enum class MessageOrigin { FIXTURE, BACKFILL, LIVE }

/** Long-running work the screens show progress for. */
data class Activity(val kind: ActivityKind, val count: Int = 0)

enum class ActivityKind { RESTORING, LOADING_PERSONA, READING_INBOX, PROCESSING, REBUILDING, IMPORTING, CLEARING }

/** One imported statement and how its lines met the ledger. */
data class ImportedStatement(
    val id: String,
    /** The file name, or the fixture's statement id. */
    val name: String,
    val instrumentId: String?,
    val instrumentType: InstrumentType,
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val openingBalance: Money,
    val closingBalance: Money,
    val lines: Int,
    /** Lines that landed on a transaction a message had already captured. */
    val matched: Int,
    /** Lines nothing else reported: they became transactions of their own. */
    val added: Int,
    /** The ledger refused it: it names no instrument the ledger knows, or it doesn't balance. */
    val rejected: Boolean,
)
