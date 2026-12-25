package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.statement.OpenedStatement
import com.manikant.valo.core.data.statement.StatementOpen
import com.manikant.valo.core.data.statement.StatementRead
import com.manikant.valo.core.data.statement.StatementReader
import com.manikant.valo.core.database.LedgerStore
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.SourceType
import kotlinx.coroutines.CancellationException

/**
 * The repository's statement imports (APP_SPEC O-08, C-04, A-05): finds the account a statement
 * belongs to, or asks; adds it to the ledger only if the ledger can place it; says what it added.
 * Runs under the repository's lock.
 *
 * - **Account:** the one the user picked or added, else the account or card of the same kind whose
 *   last 4 digits the file prints. A file that prints no number, a number no account has, or that
 *   reads like the other kind (a card's statement from the bank account button) asks which
 *   account it is ([StatementImportOutcome.NeedsAccount]), and is kept in memory for the answer.
 * - **Kind:** card statements are read as owed, so their spends stay spends.
 * - **Currency:** the account's own, as the ledger knows it, else the user's home currency, never a
 *   fixed one (QA-09; [statementCurrency]).
 * - **Never kept when it fails:** a statement the build throws on, or that the ledger rejects, is
 *   taken back before anything is stored, and the import says why.
 */
internal class StatementImports(
    private val reader: StatementReader,
    private val store: LedgerStore,
    private val holder: PipelineStateHolder,
    private val session: () -> PipelineSession,
    /** Starts real capture when the session is empty or restored, so the statement joins it. */
    private val startRealSession: suspend () -> Unit,
    /** The user's home currency: a statement's amounts are in it when its account has none yet. */
    private val homeCurrency: suspend () -> Currency,
) {
    /** The file that asked which account it is, by its URI, until it is imported or discarded. */
    @Volatile
    private var pending: Pair<String, OpenedStatement>? = null

    fun discard() {
        pending = null
    }

    suspend fun import(file: PickedFile, password: CharArray?, target: StatementTarget): StatementImportOutcome {
        val opened = try {
            open(file, password, target)
        } finally {
            password?.fill(Char.MIN_VALUE)
        }
        return when (opened) {
            is StatementOpen.Failed -> StatementImportOutcome.Failed(opened.problem)
            is StatementOpen.Opened -> import(file, opened.statement, target)
        }.also { if (it is StatementImportOutcome.Imported) pending = null }
    }

    /** The kept file when this answers its question, else the file read again. */
    private suspend fun open(file: PickedFile, password: CharArray?, target: StatementTarget): StatementOpen {
        val answer = target is StatementTarget.Existing || target is StatementTarget.Added
        val kept = pending?.takeIf { (uri, _) -> answer && password == null && uri == file.uri }?.second
        if (kept != null) return StatementOpen.Opened(kept)
        return reader.open(file, password).also { opened ->
            pending = (opened as? StatementOpen.Opened)?.let { file.uri to it.statement }
        }
    }

    private suspend fun import(
        file: PickedFile,
        opened: OpenedStatement,
        target: StatementTarget,
    ): StatementImportOutcome {
        val kind = session().kind
        if (kind == SessionKind.EMPTY || kind == SessionKind.RESTORED) startRealSession()
        val printed = opened.printed.last4
        return when (target) {
            is StatementTarget.ByNumber -> if (target.last4 == null) {
                find(file, opened, target.type)
            } else {
                add(file, opened, target, target.last4)
            }

            is StatementTarget.Existing -> {
                val known = holder.state.value.ledger.instrument(target.instrumentId)
                add(file, opened, target, known?.last4 ?: printed)
            }

            is StatementTarget.New -> add(file, opened, target, last4 = null)

            is StatementTarget.Added -> added(file, opened, target)
        }
    }

    /** The account of the statement's kind with the number it prints, else the question. */
    private suspend fun find(file: PickedFile, opened: OpenedStatement, type: InstrumentType): StatementImportOutcome {
        val printed = opened.printed
        val accounts = accounts()
        val otherKind = printed.type != null && owed(printed.type) != owed(type)
        val match = printed.last4?.takeUnless { otherKind }?.let { last4 ->
            accounts.singleOrNull { it.last4 == last4 && owed(it.type) == owed(type) }
        }
        return when {
            otherKind -> StatementImportOutcome.NeedsAccount(printed, AccountQuestion.OTHER_KIND, accounts)

            match != null -> add(file, opened, StatementTarget.Existing(match.id, match.type), printed.last4)

            // A file that can't be read says so before anyone is asked which account it is.
            else -> when (val read = opened.read(type, printed.last4, homeCurrency())) {
                is StatementRead.Failed -> StatementImportOutcome.Failed(read.problem)

                is StatementRead.Read -> StatementImportOutcome.NeedsAccount(
                    printed,
                    if (printed.last4 == null) AccountQuestion.NO_NUMBER else AccountQuestion.UNKNOWN_NUMBER,
                    accounts,
                )
            }
        }
    }

    /** Saves the account the user added, as confirmed by them, and imports onto it; undone if that fails. */
    private suspend fun added(
        file: PickedFile,
        opened: OpenedStatement,
        target: StatementTarget.Added,
    ): StatementImportOutcome {
        val last4 = target.last4?.takeIf { it.length == LAST4 && it.all(Char::isDigit) }
        val instrument = Instrument(
            id = newId(target.type, target.label, last4),
            type = target.type,
            issuer = null,
            last4 = last4,
            label = target.label.trim(),
            fundedBy = null,
            statementDay = null,
            dueDay = null,
            confirmedByUser = true,
        )
        val earlier = store.instrumentChoices().firstOrNull { it.instrumentId == instrument.id }
        store.saveInstrumentChoice(InstrumentChoice(instrument))
        session().choices = store.instrumentChoices()
        val outcome = add(
            file,
            opened,
            StatementTarget.Existing(instrument.id, instrument.type),
            last4 ?: opened.printed.last4,
        )
        if (outcome !is StatementImportOutcome.Imported) {
            if (earlier != null) store.saveInstrumentChoice(earlier) else store.deleteInstrumentChoice(instrument.id)
            session().choices = store.instrumentChoices()
        }
        return outcome
    }

    /**
     * Its number's id, like an instrument a message discovers (so its messages land on it), unless
     * an account of the other kind has it; a name's id for one without a number.
     */
    private fun newId(type: InstrumentType, label: String, last4: String?): String {
        val slug = type.name.lowercase().replace('_', '-')
        val name = label.lowercase().filter(Char::isLetterOrDigit).ifEmpty { "statement" }
        if (last4 == null) return "i-$slug-$name"
        val taken = holder.state.value.ledger.instrument("i-$last4")
        return if (taken == null || owed(taken.type) == owed(type)) "i-$last4" else "i-$last4-$slug"
    }

    /** Reads it as [target]'s kind and adds it; [last4] goes into its line ids. */
    private suspend fun add(
        file: PickedFile,
        opened: OpenedStatement,
        target: StatementTarget,
        last4: String?,
    ): StatementImportOutcome {
        val currency = statementCurrency(target, last4, holder.state.value.ledger, homeCurrency())
        return when (val read = opened.read(target.type, last4, currency)) {
            is StatementRead.Failed -> StatementImportOutcome.Failed(read.problem)
            is StatementRead.Read -> addStatement(PendingStatement(file.name, read.statement, target))
        }
    }

    /**
     * Rebuilds with [pending] added. A statement that makes the build fail, or that the ledger
     * rejects, is taken back before anything is stored, so it never breaks a later rebuild.
     */
    @Suppress("TooGenericExceptionCaught") // Any failure of the build means: not this statement.
    private suspend fun addStatement(pending: PendingStatement): StatementImportOutcome {
        val session = session()
        val known = session.statementLineIds()
        val earlier = session.addStatement(pending)
        val built = try {
            holder.rebuildIf(session) { pending.statement.id !in it.rejectedStatements }
        } catch (e: CancellationException) {
            session.undoStatement(pending, earlier)
            throw e
        } catch (e: RuntimeException) {
            session.undoStatement(pending, earlier)
            return StatementImportOutcome.Failed(ImportProblem.Other("ledger: ${e::class.simpleName}"))
        }
        if (built == null) session.undoStatement(pending, earlier)
        return built?.let { imported(pending, known, it) }
            ?: StatementImportOutcome.Failed(ImportProblem.AccountNotFound)
    }

    /** What [pending] added to [built]: lines not in [known] (lines imported before) are new. */
    private fun imported(pending: PendingStatement, known: Set<String>, built: BuiltLedger): StatementImportOutcome {
        val view = built.view
        val lines = pending.statement.lines
        val fresh = lines.filter { it.id !in known }
        val matched = fresh.count { line ->
            val transaction = view.transactionForSource(line.id) ?: return@count false
            view.sourcesOf(transaction.id).any { it.sourceType != SourceType.STATEMENT }
        }
        return StatementImportOutcome.Imported(
            statement = built.statements.first { it.id == pending.statement.id },
            added = fresh.size - matched,
            matched = matched,
            alreadyImported = lines.size - fresh.size,
        )
    }

    /** The accounts and cards a statement can belong to, as the user sees them now. */
    private fun accounts(): List<Instrument> = holder.state.value.ledger.instruments.filter {
        it.type in STATEMENT_TYPES
    }

    private companion object {
        const val LAST4 = 4
        val STATEMENT_TYPES = setOf(InstrumentType.BANK_ACCOUNT, InstrumentType.CREDIT_CARD, InstrumentType.BNPL)

        /** Cards and BNPL accounts print what is owed; bank accounts what is held. */
        fun owed(type: InstrumentType) = type == InstrumentType.CREDIT_CARD || type == InstrumentType.BNPL
    }
}

/**
 * The currency a statement for [target] is read in: the account's own, as [ledger] knows it
 * ([accountCurrency]), for the account picked or the one with the statement's [last4] digits;
 * else [home], the user's home currency (a new account, or one the ledger has no amounts for).
 */
internal fun statementCurrency(target: StatementTarget, last4: String?, ledger: LedgerView, home: Currency): Currency {
    val account = when (target) {
        is StatementTarget.Existing -> ledger.accountCurrency(target.instrumentId)

        is StatementTarget.ByNumber -> last4?.let { digits ->
            ledger.instruments.filter { it.last4 == digits }
                .mapNotNull { ledger.accountCurrency(it.id) }.distinct().singleOrNull()
        }

        is StatementTarget.New, is StatementTarget.Added -> null
    }
    return account ?: home
}

/**
 * The currency [instrumentId] holds its money in: that of its latest printed balance (a card's
 * limit stays in its own currency whatever was spent abroad), else of most of its transactions;
 * `null` when the ledger has none for it.
 */
internal fun LedgerView.accountCurrency(instrumentId: String): Currency? {
    val own = transactionsOn(instrumentId)
    return own.lastOrNull { it.balanceAfter != null }?.balanceAfter?.currency
        ?: own.groupingBy { it.amount.currency }.eachCount().maxByOrNull { it.value }?.key
}
