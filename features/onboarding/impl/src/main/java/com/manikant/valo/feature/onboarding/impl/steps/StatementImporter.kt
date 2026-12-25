package com.manikant.valo.feature.onboarding.impl.steps

import com.manikant.valo.core.data.pipeline.AccountQuestion
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.StatementAccount
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** How the last statement import went. */
internal sealed interface ImportStatus {
    data object Idle : ImportStatus

    data object Importing : ImportStatus

    /**
     * In the ledger, on [account] (its label): [added] new lines, [matched] that landed on payments
     * Valo already had, [alreadyImported] that an earlier statement had.
     */
    data class Imported(val account: String?, val added: Int, val matched: Int, val alreadyImported: Int) :
        ImportStatus

    /** The PDF is locked: ask for its password and try again. */
    data class NeedsPassword(val file: PickedFile, val type: InstrumentType, val wrong: Boolean) : ImportStatus

    /** Which account is it? [type] is the button the user pressed; [printed] what the file says. */
    data class ChooseAccount(
        val file: PickedFile,
        val type: InstrumentType,
        val printed: StatementAccount,
        val question: AccountQuestion,
        val accounts: List<Instrument>,
    ) : ImportStatus {
        /** The kind the new account starts as: what the file says, else the button. */
        val suggestedType: InstrumentType
            get() = printed.type ?: type
    }

    /** Nothing was imported, because of [problem]; [pdf] tells which advice fits. */
    data class Failed(val problem: ImportProblem, val pdf: Boolean) : ImportStatus
}

/** An account the user adds for a statement: its kind, name and, if they know it, last 4 digits. */
internal data class NewAccount(val type: InstrumentType, val label: String, val last4: String?)

/**
 * Imports a statement the user picked, as a bank account's or a card's, onto the account whose
 * number it prints; when it prints none (or one Valo doesn't know, or looks like the other kind)
 * the user picks an account or adds one ([ImportStatus.ChooseAccount]). Shared by O-08 and C-04
 * Data sources; runs in its screen's [scope].
 */
internal class StatementImporter(private val pipeline: PipelineRepository, private val scope: CoroutineScope) {

    private val mutableStatus = MutableStateFlow<ImportStatus>(ImportStatus.Idle)
    val status: StateFlow<ImportStatus> = mutableStatus.asStateFlow()

    /** [password] is used once and then cleared. */
    fun import(file: PickedFile, type: InstrumentType, password: CharArray? = null) =
        run(file, type, password, StatementTarget.ByNumber(type, last4 = null))

    /** The answer to [ImportStatus.ChooseAccount]: one of the user's accounts. */
    fun useAccount(question: ImportStatus.ChooseAccount, account: Instrument) =
        run(question.file, question.type, password = null, StatementTarget.Existing(account.id, account.type))

    /** The answer to [ImportStatus.ChooseAccount]: a new account. */
    fun addAccount(question: ImportStatus.ChooseAccount, account: NewAccount) = run(
        question.file,
        question.type,
        password = null,
        StatementTarget.Added(account.type, account.label.trim(), account.last4?.takeIf { it.length == LAST4 }),
    )

    private fun run(file: PickedFile, type: InstrumentType, password: CharArray?, target: StatementTarget) {
        mutableStatus.value = ImportStatus.Importing
        scope.launch {
            val outcome = try {
                pipeline.importStatement(file, password, target)
            } finally {
                password?.fill(' ')
            }
            mutableStatus.value = status(outcome, file, type)
        }
    }

    private fun status(outcome: StatementImportOutcome, file: PickedFile, type: InstrumentType) = when (outcome) {
        is StatementImportOutcome.Imported -> ImportStatus.Imported(
            account = outcome.statement.instrumentId?.let { pipeline.state.value.ledger.instrument(it)?.label },
            added = outcome.added,
            matched = outcome.matched,
            alreadyImported = outcome.alreadyImported,
        )

        is StatementImportOutcome.NeedsAccount ->
            ImportStatus.ChooseAccount(file, type, outcome.printed, outcome.question, outcome.accounts)

        is StatementImportOutcome.Failed -> when (outcome.problem) {
            ImportProblem.NeedsPassword -> ImportStatus.NeedsPassword(file, type, wrong = false)
            ImportProblem.WrongPassword -> ImportStatus.NeedsPassword(file, type, wrong = true)
            else -> ImportStatus.Failed(outcome.problem, file.isPdf)
        }
    }

    fun dismiss() {
        if (mutableStatus.value is ImportStatus.ChooseAccount) pipeline.discardPendingStatement()
        mutableStatus.value = ImportStatus.Idle
    }

    private companion object {
        const val LAST4 = 4
    }
}
