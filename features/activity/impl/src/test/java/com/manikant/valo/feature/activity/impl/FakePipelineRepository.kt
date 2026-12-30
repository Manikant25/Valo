package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.llm.LiteReason
import com.manikant.valo.core.data.llm.ModelRunOutcome
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.core.data.llm.ModelWorkRequest
import com.manikant.valo.core.data.llm.ModelWorkState
import com.manikant.valo.core.data.pipeline.CaptureSourceStatus
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.fx.FxRate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.datetime.LocalDate

/** A repository whose state the test sets, recording the tags the screen asked for. */
class FakePipelineRepository(initial: PipelineState = PipelineState()) : PipelineRepository {

    override val state = MutableStateFlow(initial)
    override val personas = emptyList<String>()
    override val pdfImportSupported = false
    override val modelStatus = MutableStateFlow<ModelStatus>(ModelStatus.Lite(LiteReason.NoRuntime))
    override val modelWork = MutableStateFlow(ModelWorkState.Idle)

    override suspend fun decideInstrument(choice: InstrumentChoice) = Unit

    override suspend fun forgetInstrumentChoice(instrumentId: String) = Unit

    override fun captureSources() = emptyList<CaptureSourceStatus>()

    override suspend fun loadPersona(persona: String, withStatements: Boolean, withMerchantCorrections: Boolean) = Unit

    override suspend fun backfill(sourceType: SourceType, limit: Int?) = 0

    override fun startModelWork() = Unit

    override fun cancelModelWork() = Unit

    override suspend fun retryModel() = Unit

    override suspend fun runModelWork(request: ModelWorkRequest, maxMessages: Int?) = ModelRunOutcome.Done

    override suspend fun confirm(itemId: String, correction: ExtractedTransaction?, rememberSender: Boolean) = Unit

    override suspend fun addQuickAdd(message: RawMessage, transaction: ExtractedTransaction) = Unit

    override suspend fun dismiss(itemId: String) = Unit

    override suspend fun importStatement(file: PickedFile, password: CharArray?, target: StatementTarget) =
        error("not used") as StatementImportOutcome

    /** The tags the screen asked for: transaction id → category id. */
    val tagged = mutableListOf<Pair<String, String?>>()

    override suspend fun tagMerchant(transactionId: String, categoryId: String?) {
        tagged += transactionId to categoryId
    }

    /** The rates the screen set: (from, to, day) → the rate, or null to forget it. */
    val rates = mutableListOf<Pair<Triple<Currency, Currency, LocalDate>, FxRate?>>()

    override suspend fun setRate(from: Currency, to: Currency, day: LocalDate, rate: FxRate?) {
        rates += Triple(from, to, day) to rate
    }

    /** The transaction edits the screen asked for. */
    val edited = mutableListOf<TransactionEdit>()

    override suspend fun editTransaction(edit: TransactionEdit) {
        edited += edit
    }

    override suspend fun clearAll() = Unit
}
