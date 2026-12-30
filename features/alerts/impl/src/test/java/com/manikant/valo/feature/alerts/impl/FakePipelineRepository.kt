package com.manikant.valo.feature.alerts.impl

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
import kotlinx.coroutines.flow.MutableStateFlow

/** A repository whose state the test sets, recording the instrument decisions the screen made. */
internal class FakePipelineRepository(initial: PipelineState = PipelineState()) : PipelineRepository {

    override val state = MutableStateFlow(initial)
    override val personas = emptyList<String>()
    override val pdfImportSupported = false
    override val modelStatus = MutableStateFlow<ModelStatus>(ModelStatus.Lite(LiteReason.NoRuntime))
    override val modelWork = MutableStateFlow(ModelWorkState.Idle)

    val decided = mutableListOf<InstrumentChoice>()
    val forgotten = mutableListOf<String>()

    override suspend fun decideInstrument(choice: InstrumentChoice) {
        decided += choice
    }

    override suspend fun forgetInstrumentChoice(instrumentId: String) {
        forgotten += instrumentId
    }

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

    override suspend fun setRate(
        from: com.manikant.valo.core.common.money.Currency,
        to: com.manikant.valo.core.common.money.Currency,
        day: kotlinx.datetime.LocalDate,
        rate: com.manikant.valo.core.model.fx.FxRate?,
    ) = Unit

    override suspend fun editTransaction(edit: com.manikant.valo.core.model.TransactionEdit) = Unit

    override suspend fun tagMerchant(transactionId: String, categoryId: String?) = Unit

    override suspend fun clearAll() = Unit
}
