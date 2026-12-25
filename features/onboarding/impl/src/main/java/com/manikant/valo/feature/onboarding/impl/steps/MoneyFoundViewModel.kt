package com.manikant.valo.feature.onboarding.impl.steps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.modelstore.ModelState
import com.manikant.valo.ai.modelstore.ModelStore
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.dailyRates
import com.manikant.valo.core.model.Instrument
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
    /** ISO codes of the currencies amounts were found in besides the home currency, sorted. */
    val otherCurrencies: List<String> = emptyList(),
)

/** O-08's question about daily exchange rates, asked once amounts in another currency turn up. */
internal enum class RatesPrompt {
    /** Nothing in another currency, or the user said "Not now". */
    Hidden,

    /** "I see amounts in USD too. Turn on daily exchange rates?" */
    Ask,

    /** Daily exchange rates are on. */
    On,
}

internal data class MoneyFoundUiState(
    val found: MoneyFound = MoneyFound(),
    val smsReadable: Boolean = false,
    val statementsChosen: Boolean = true,
    val importStatus: ImportStatus = ImportStatus.Idle,
    /** Where Valo's brain is, for O-14's summary. */
    val brain: ModelState? = null,
    val ratesPrompt: RatesPrompt = RatesPrompt.Hidden,
)

/**
 * O-08 Reading your money, O-09's summary and O-14's: the counters come from the pipeline's
 * state as it reads. [startReading] reads the SMS inbox once, when SMS was chosen and allowed (the
 * templates run at once; unknown formats wait for Valo's brain). Statements import into the same
 * ledger. The user can move on at any time; reading carries on while the app is open. When
 * amounts in another currency turn up, it asks whether to turn on daily exchange rates
 * (APP_SPEC O-08): "Not now" leaves those amounts unconverted, and the switch stays in Settings.
 */
internal class MoneyFoundViewModel(
    private val pipeline: PipelineRepository,
    private val access: SourceAccess,
    private val store: OnboardingStateStore,
    brain: ModelStore,
    private val preferences: AppPreferencesRepository,
) : ViewModel() {

    private val importer = StatementImporter(pipeline, viewModelScope)
    private var readStarted = false

    /** "Not now" on the exchange-rates question, for this screen. */
    private val ratesDeclined = MutableStateFlow(false)

    private val ratesChoice = combine(preferences.dailyRates, ratesDeclined) { on, declined -> on to declined }

    val state: StateFlow<MoneyFoundUiState> =
        combine(
            pipeline.state,
            store.extras,
            importer.status,
            brain.state,
            ratesChoice,
        ) { pipelineState, extras, import, model, (ratesOn, declined) ->
            val chosen = access.chosen(extras)
            val found = pipelineState.toFound()
            MoneyFoundUiState(
                found = found,
                smsReadable = DataSource.Sms in chosen && access.status(DataSource.Sms)?.hasAccess == true,
                statementsChosen = DataSource.Statements in chosen,
                importStatus = import,
                brain = model,
                ratesPrompt = ratesPrompt(found, ratesOn, declined),
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, MoneyFoundUiState())

    /** Turns daily exchange rates on, from O-08's question. */
    fun turnOnRates() {
        viewModelScope.launch { preferences.setDailyRates(true) }
    }

    /** "Not now": those amounts stay unconverted; the switch is in Settings. */
    fun declineRates() {
        ratesDeclined.value = true
    }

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
    fun importStatement(file: PickedFile, type: InstrumentType, password: CharArray? = null) =
        importer.import(file, type, password)

    /** The account the user picked for the statement that asked which account it is. */
    fun useStatementAccount(question: ImportStatus.ChooseAccount, account: Instrument) =
        importer.useAccount(question, account)

    /** The account the user added for the statement that asked which account it is. */
    fun addStatementAccount(question: ImportStatus.ChooseAccount, account: NewAccount) =
        importer.addAccount(question, account)

    fun dismissImportStatus() = importer.dismiss()
}

/** Asked only once something is in another currency, and until the user answers. */
internal fun ratesPrompt(found: MoneyFound, ratesOn: Boolean, declined: Boolean): RatesPrompt = when {
    found.otherCurrencies.isEmpty() -> RatesPrompt.Hidden
    ratesOn -> RatesPrompt.On
    declined -> RatesPrompt.Hidden
    else -> RatesPrompt.Ask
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
        otherCurrencies = ledger.transactions.map { it.amount.currency }.filter { it != ledger.homeCurrency }
            .map { it.code }.distinct().sorted(),
    )
}
