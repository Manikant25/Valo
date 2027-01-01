package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.llm.ModelRunOutcome
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.core.data.llm.ModelWorkRequest
import com.manikant.valo.core.data.llm.ModelWorkState
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.ingest.review.ReviewItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate

/**
 * The whole S2 pipeline behind one interface: messages (a generator persona, the SMS inbox, live
 * notifications) go through the ingest pipeline, the reconciler and the merchant resolver into
 * one ledger that is stored in the encrypted database and read by the engines. Statements are
 * imported into the same ledger.
 *
 * Message text stays in memory on the device. Nothing here logs text, amounts or passwords.
 */
@Suppress("TooManyFunctions") // One operation per thing the screens can ask of the pipeline.
interface PipelineRepository {

    val state: StateFlow<PipelineState>

    val messages: Flow<List<MessageTrace>> get() = state.map { it.messages }.distinctUntilChanged()

    val instruments: Flow<List<Instrument>> get() = state.map { it.ledger.instruments }.distinctUntilChanged()

    /** Transactions with their sources and links. */
    val ledger: Flow<LedgerView> get() = state.map { it.ledger }.distinctUntilChanged()

    val reviewQueue: Flow<List<ReviewItem>> get() = state.map { it.reviewQueue }.distinctUntilChanged()

    val snapshot: Flow<LedgerSnapshot> get() = ledger.map { it.snapshot }

    /** Generator personas packaged with this build (debug builds only); empty when there are none. */
    val personas: List<String>

    /** Whether this device can read PDF statements; CSV always works. */
    val pdfImportSupported: Boolean

    /** The capture sources in this build (no SMS in the Play build) and whether each has access. */
    fun captureSources(): List<CaptureSourceStatus>

    /**
     * Replaces everything with generator persona [persona]: its messages replayed through the real
     * pipeline, oldest first, and, with [withStatements], its monthly statements imported.
     * [withMerchantCorrections] adds one category rule per merchant, as if the user had corrected
     * each once (the generator's merchants are fictional, so the seed dictionary knows none).
     */
    suspend fun loadPersona(persona: String, withStatements: Boolean = true, withMerchantCorrections: Boolean = true)

    /**
     * Reads the history of the [sourceType] sources (the SMS inbox), newest first, at most [limit]
     * messages, and runs it through the pipeline. Returns how many messages were read.
     *
     * The templates run at once; messages they can't read wait in review and, when the on-device
     * model can be used, for the model's background work ([modelWork]), which this schedules.
     */
    suspend fun backfill(sourceType: SourceType, limit: Int? = null): Int

    /** Whether messages no template reads go to the on-device model, or only to review (lite mode). */
    val modelStatus: StateFlow<ModelStatus>

    /** The model's background work; its progress is in [PipelineState.modelQueue]. */
    val modelWork: Flow<ModelWorkState>

    /** Schedules the model's background work for the messages waiting now. */
    fun startModelWork()

    /** Stops the model's background work; the messages keep waiting, in review. */
    fun cancelModelWork()

    /** Forgets that the model failed to load, so the next run tries again. */
    suspend fun retryModel()

    /**
     * The background work itself: runs the model over the waiting messages, newest first, at most
     * [maxMessages]. In a new process it first reads [ModelWorkRequest.sourceType] again, as the
     * messages were kept in memory only. Never throws for a model that can't be used.
     */
    suspend fun runModelWork(request: ModelWorkRequest, maxMessages: Int? = null): ModelRunOutcome

    /**
     * Confirms review item [itemId] as proposed, or as the user's [correction]; teaches a learned
     * template. An item from an unexpected sender teaches one only with [rememberSender]: the user
     * then trusts that sender for the message's format, and its next message in it counts on its own.
     */
    suspend fun confirm(itemId: String, correction: ExtractedTransaction? = null, rememberSender: Boolean = false)

    /**
     * Adds a quick-add the user checked (A-04): [message] is the sentence (`QUICK_ADD`),
     * [transaction] what they confirmed. It goes into the ledger and is stored, so it survives a
     * restart; it teaches no template, and it is cash unless the sentence names how it was paid.
     */
    suspend fun addQuickAdd(message: RawMessage, transaction: ExtractedTransaction)

    /** The user says review item [itemId] moved no money. */
    suspend fun dismiss(itemId: String)

    /**
     * Imports a statement file into the ledger. [password] is used once and then cleared; it is
     * never stored or logged.
     *
     * With [StatementTarget.ByNumber] and no number, the account is the one whose number the file
     * prints; when it prints none, or one no account has, or reads like the other kind (a card's
     * statement from the bank button), this asks which account it is
     * ([StatementImportOutcome.NeedsAccount]) and keeps the file in memory: import it again with
     * [StatementTarget.Existing] or [StatementTarget.Added] and no password, or
     * [discardPendingStatement]. A statement the ledger can't place is never kept.
     */
    suspend fun importStatement(file: PickedFile, password: CharArray?, target: StatementTarget): StatementImportOutcome

    /** Forgets the statement file kept in memory for [StatementImportOutcome.NeedsAccount]. */
    fun discardPendingStatement() = Unit

    /**
     * Saves what the user decided about one instrument (confirmed with a label, type, funding and
     * statement days; merged into another; not theirs) and applies it: the ledger is rebuilt
     * with it, and every later rebuild applies it again. A restored ledger, whose messages
     * weren't kept, gets the labels, types, merges and "not mine" at once; transfer kinds follow at
     * its next rebuild.
     */
    suspend fun decideInstrument(choice: InstrumentChoice)

    /** Forgets what the user decided about [instrumentId]: undoes a merge or "not mine". */
    suspend fun forgetInstrumentChoice(instrumentId: String)

    /**
     * Tags the payee of transaction [transactionId] with [categoryId], a v1 category or one the
     * user named (`Categories.idFor`): every payment to it, past and future, gets that category,
     * on every screen. Stored as a rule, so it survives a restart and teaches later messages; a
     * new tag for the same payee replaces the old. Nothing happens for a transaction whose kind
     * fixes its category or gives it none (`MerchantTags.taggable`). A null [categoryId] takes the
     * payee's tag away: its payments get what Valo finds for them again, or none.
     */
    suspend fun tagMerchant(transactionId: String, categoryId: String?)

    /**
     * Saves what the user changed about one transaction ([TransactionEdit]) and shows the ledger
     * with it at once; it survives rebuilds and restarts. A transaction Valo captured keeps the
     * bank's amount and date unless the edit is a correction ("This number looks wrong"), and a
     * delete of one excludes it (restorable); one the user added by
     * hand takes them, and can be deleted. An edit that changes nothing is forgotten (a restore).
     */
    suspend fun editTransaction(edit: TransactionEdit)

    /**
     * The user's answer to "Is [payee] you?" (#294): [payee], as printed, is or is not their own
     * account at a bank Valo doesn't read. Kept with the profile; the ledger is rebuilt with it,
     * so money sent to it is (or stops being) a transfer rather than spending. Ignored while a
     * generator persona is on show: its payees aren't the user's.
     */
    suspend fun decideOwnName(payee: String, isOwn: Boolean) = Unit

    /**
     * Sets the exchange rate for [from] → [to] on [day] ("Set a rate"): amounts in [from] that day
     * without a rate their card billed convert with it, on every screen, and it survives restarts.
     * A null [rate] (1 [from] = [rate] [to]) forgets the user's rate for that day.
     */
    suspend fun setRate(from: Currency, to: Currency, day: LocalDate, rate: FxRate?)

    /** Deletes everything: the database (ledger, learned templates, rules) and the messages in memory. */
    suspend fun clearAll()
}

/** One capture source of this build. */
data class CaptureSourceStatus(
    val sourceType: SourceType,
    val hasAccess: Boolean,
    /** Runtime permissions to ask for; empty when access is granted in system settings (notifications). */
    val requiredPermissions: List<String>,
)

/** A file the user picked with the system file picker. */
data class PickedFile(
    /** The `content://` URI, as a string. */
    val uri: String,
    val name: String,
    val isPdf: Boolean,
)

/** Which instrument a statement belongs to; its type decides whether the balances are held or owed. */
sealed interface StatementTarget {
    val type: InstrumentType

    /** An instrument the ledger already knows. */
    data class Existing(val instrumentId: String, override val type: InstrumentType) : StatementTarget

    /** Matched by the last 4 digits the statement prints (or [last4], when given). */
    data class ByNumber(override val type: InstrumentType, val last4: String?) : StatementTarget

    /** An instrument without a number that the ledger may not know yet, such as a BNPL account. */
    data class New(override val type: InstrumentType, val issuer: String) : StatementTarget

    /**
     * An account or card the user adds for this statement: saved as confirmed by them, with
     * [label] and, when they know it, its [last4] (4 digits).
     */
    data class Added(override val type: InstrumentType, val label: String, val last4: String?) : StatementTarget
}

/** The account or card a statement file prints, as far as it says: its last 4 digits, its kind. */
data class StatementAccount(val last4: String? = null, val type: InstrumentType? = null)

sealed interface StatementImportOutcome {
    /**
     * In the ledger. Of the statement's lines, [added] became transactions of their own,
     * [matched] landed on payments Valo already had from messages, and [alreadyImported] were in
     * a statement imported before (an overlapping export, the same month's other file).
     */
    data class Imported(
        val statement: ImportedStatement,
        val added: Int = statement.added,
        val matched: Int = statement.matched,
        val alreadyImported: Int = 0,
    ) : StatementImportOutcome

    /**
     * Which account is it? Nothing was imported yet; the file is kept in memory. [printed] is
     * what the file says, [accounts] the accounts and cards the user can pick from.
     */
    data class NeedsAccount(
        val printed: StatementAccount,
        val question: AccountQuestion,
        val accounts: List<Instrument>,
    ) : StatementImportOutcome

    data class Failed(val problem: ImportProblem) : StatementImportOutcome
}

/** Why an import asks which account the statement is for. */
enum class AccountQuestion {
    /** The file prints no account or card number. */
    NO_NUMBER,

    /** It prints a number no account or card in Valo has. */
    UNKNOWN_NUMBER,

    /** It reads like the other kind: a card's statement from the bank account button, or the reverse. */
    OTHER_KIND,
}

/** Why a statement didn't import, in terms the import screen can explain. */
sealed interface ImportProblem {
    data object NeedsPassword : ImportProblem

    data object WrongPassword : ImportProblem

    /** A scan or a photo: there is no text to read. */
    data object NoText : ImportProblem

    data object PdfNotSupported : ImportProblem

    data object UnsupportedLayout : ImportProblem

    data object TooLarge : ImportProblem

    data object Unreadable : ImportProblem

    /** Opening + credits − debits ≠ closing: something was read wrongly. */
    data class DoesNotBalance(val expectedClosing: Money, val printedClosing: Money) : ImportProblem

    /** A running balance doesn't follow from the amounts (at [row]). */
    data class RunningBalanceBroken(val row: Int) : ImportProblem

    /** No row has the columns a statement needs (a date, a description, amounts). */
    data object NoHeader : ImportProblem

    /** The date at [row] can't be read. */
    data class BadDate(val row: Int, val text: String) : ImportProblem

    /** The amount in [column] at [row] can't be read. */
    data class BadAmount(val row: Int, val column: String, val text: String) : ImportProblem

    /** [row] has an amount in both the debit and the credit column, or in neither. */
    data class AmbiguousAmount(val row: Int) : ImportProblem

    /** [row]'s debit/credit column says neither. */
    data class BadIndicator(val row: Int, val text: String) : ImportProblem

    /** A transaction-like [row] after the table ended (a row whose date wasn't a date). */
    data class RowAfterTable(val row: Int) : ImportProblem

    /** The file ends in the middle of [row]: it was cut short. */
    data class CutShort(val row: Int) : ImportProblem

    /** Rows from [row] on come after the last running balance, and no closing balance checks them. */
    data class Unchecked(val row: Int) : ImportProblem

    data object NoTransactions : ImportProblem

    /** Neither a balance column nor printed opening and closing balances: it can't be checked. */
    data object BalancesUnknown : ImportProblem

    /** The ledger couldn't put it on the account chosen (it's gone, or the user said it isn't theirs). */
    data object AccountNotFound : ImportProblem

    /** Any other reading problem, described for a developer. */
    data class Other(val detail: String) : ImportProblem
}
