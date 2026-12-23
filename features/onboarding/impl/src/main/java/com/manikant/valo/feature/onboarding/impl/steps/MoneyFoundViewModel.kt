package com.manikant.valo.feature.onboarding.impl.steps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.modelstore.ModelState
import com.manikant.valo.ai.modelstore.ModelStore
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.feature.onboarding.impl.flow.DataSource
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingStateStore
import com.manikant.valo.feature.onboarding.impl.flow.SourceAccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What Valo has found so far: O-08's live counters, O-09's list and O-14's summary. */
internal data class MoneyFound(
    val messagesChecked: Int = 0,
    val transactions: Int = 0,
    val accounts: Int = 0,
    val cards: Int = 0,
    /** Messages in formats no template reads, waiting for Valo's brain. */
    val waitingForBrain: Int = 0,
    /** Instrument labels, accounts first, for O-09. */
    val labels: List<String> = emptyList(),
    val busy: Boolean = false,
)

/** How the last statement import went. */
internal sealed interface ImportStatus {
    data object Idle : ImportStatus

    data object Importing : ImportStatus

    data class Imported(val lines: Int) : ImportStatus

    /** The PDF is locked: ask for its password and try again. */
    data class NeedsPassword(val file: PickedFile, val type: InstrumentType, val wrong: Boolean) : ImportStatus

    data class Failed(val problem: ImportProblem) : ImportStatus
}

internal data class MoneyFoundUiState(
    val found: MoneyFound = MoneyFound(),
    val smsReadable: Boolean = false,
    val statementsChosen: Boolean = true,
    val importStatus: ImportStatus = ImportStatus.Idle,
    /** Where Valo's brain is, for O-14's summary. */
    val brain: ModelState? = null,
)

/**
 * O-08 Reading your money, O-09's summary and O-14's: the counters come from the pipeline's
 * state as it reads. [startReading] reads the SMS inbox once, when SMS was chosen and allowed (the
 * templates run at once; unknown formats wait for Valo's brain). Statements import into the same
 * ledger. The user can move on at any time; reading carries on while the app is open.
 */
internal class MoneyFoundViewModel(
    private val pipeline: PipelineRepository,
    private val access: SourceAccess,
    private val store: OnboardingStateStore,
    brain: ModelStore,
) : ViewModel() {

    private val importStatus = MutableStateFlow<ImportStatus>(ImportStatus.Idle)
    private var readStarted = false

    val state: StateFlow<MoneyFoundUiState> =
        combine(pipeline.state, store.extras, importStatus, brain.state) { pipelineState, extras, import, model ->
            val chosen = access.chosen(extras)
            MoneyFoundUiState(
                found = pipelineState.toFound(),
                smsReadable = DataSource.Sms in chosen && access.status(DataSource.Sms)?.hasAccess == true,
                statementsChosen = DataSource.Statements in chosen,
                importStatus = import,
                brain = model,
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, MoneyFoundUiState())

    /** Reads the SMS inbox once per onboarding, when SMS was chosen and access granted. */
    fun startReading() {
        if (readStarted) return
        readStarted = true
        viewModelScope.launch {
            val chosen = access.chosen(store.extras.first())
            if (DataSource.Sms !in chosen || access.status(DataSource.Sms)?.hasAccess != true) {
                readStarted = false
                return@launch
            }
            pipeline.backfill(SourceType.SMS)
        }
    }

    /** Imports a statement the user picked, as a bank account's or a card's. */
    fun importStatement(file: PickedFile, type: InstrumentType, password: CharArray? = null) {
        importStatus.value = ImportStatus.Importing
        viewModelScope.launch {
            val outcome = pipeline.importStatement(file, password, StatementTarget.ByNumber(type, last4 = null))
            password?.fill(' ')
            importStatus.value = when (outcome) {
                is StatementImportOutcome.Imported -> ImportStatus.Imported(outcome.statement.lines)

                is StatementImportOutcome.Failed -> when (outcome.problem) {
                    ImportProblem.NeedsPassword -> ImportStatus.NeedsPassword(file, type, wrong = false)
                    ImportProblem.WrongPassword -> ImportStatus.NeedsPassword(file, type, wrong = true)
                    else -> ImportStatus.Failed(outcome.problem)
                }
            }
        }
    }

    fun dismissImportStatus() = importStatus.update { ImportStatus.Idle }
}

private val CARD_TYPES = setOf(InstrumentType.CREDIT_CARD, InstrumentType.DEBIT_CARD)

internal fun PipelineState.toFound(): MoneyFound {
    val instruments = ledger.instruments.filter { it.type != InstrumentType.CASH }
    val cards = instruments.filter { it.type in CARD_TYPES }
    return MoneyFound(
        messagesChecked = messages.size,
        transactions = ledger.transactions.size,
        accounts = instruments.size - cards.size,
        cards = cards.size,
        waitingForBrain = modelQueue.waiting,
        labels = (instruments - cards.toSet()).map { it.label } + cards.map { it.label },
        busy = activity != null,
    )
}
