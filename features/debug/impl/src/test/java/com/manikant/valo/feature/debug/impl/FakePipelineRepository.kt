package com.manikant.valo.feature.debug.impl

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

/** A repository whose state the test sets, recording what the screens asked of it. */
class FakePipelineRepository(initial: PipelineState = PipelineState()) : PipelineRepository {

    override val state = MutableStateFlow(initial)
    override val personas = listOf("salaried", "student")
    override var pdfImportSupported = true
    var sources =
        listOf(CaptureSourceStatus(SourceType.NOTIFICATION, hasAccess = false, requiredPermissions = emptyList()))
    var importOutcome: StatementImportOutcome? = null

    val loads = mutableListOf<Triple<String, Boolean, Boolean>>()
    val backfills = mutableListOf<Int?>()
    val confirmed = mutableListOf<Pair<String, ExtractedTransaction?>>()

    /** Ids of the items confirmed with their sender remembered. */
    val trustedSenders = mutableListOf<String>()
    val dismissed = mutableListOf<String>()
    val imports = mutableListOf<Triple<PickedFile, String?, StatementTarget>>()
    var clears = 0
    var modelWorkStarts = 0
    var modelWorkCancels = 0
    var modelRetries = 0

    override val modelStatus = MutableStateFlow<ModelStatus>(ModelStatus.Lite(LiteReason.NoRuntime))
    override val modelWork = MutableStateFlow(ModelWorkState.Idle)

    override fun startModelWork() {
        modelWorkStarts++
    }

    override fun cancelModelWork() {
        modelWorkCancels++
    }

    override suspend fun retryModel() {
        modelRetries++
    }

    override suspend fun runModelWork(request: ModelWorkRequest, maxMessages: Int?) = ModelRunOutcome.Done

    override fun captureSources() = sources

    override suspend fun loadPersona(persona: String, withStatements: Boolean, withMerchantCorrections: Boolean) {
        loads += Triple(persona, withStatements, withMerchantCorrections)
    }

    override suspend fun backfill(sourceType: SourceType, limit: Int?): Int {
        backfills += limit
        return limit ?: BACKFILL_ALL
    }

    override suspend fun confirm(itemId: String, correction: ExtractedTransaction?, rememberSender: Boolean) {
        confirmed += itemId to correction
        if (rememberSender) trustedSenders += itemId
    }

    override suspend fun addQuickAdd(message: RawMessage, transaction: ExtractedTransaction) = Unit

    override suspend fun dismiss(itemId: String) {
        dismissed += itemId
    }

    override suspend fun importStatement(
        file: PickedFile,
        password: CharArray?,
        target: StatementTarget,
    ): StatementImportOutcome {
        imports += Triple(file, password?.concatToString(), target)
        return checkNotNull(importOutcome)
    }

    override suspend fun decideInstrument(choice: InstrumentChoice) = Unit

    override suspend fun forgetInstrumentChoice(instrumentId: String) = Unit

    override suspend fun setRate(
        from: com.manikant.valo.core.common.money.Currency,
        to: com.manikant.valo.core.common.money.Currency,
        day: kotlinx.datetime.LocalDate,
        rate: com.manikant.valo.core.model.fx.FxRate?,
    ) = Unit

    override suspend fun editTransaction(edit: com.manikant.valo.core.model.TransactionEdit) = Unit

    override suspend fun tagMerchant(transactionId: String, categoryId: String?) = Unit

    override suspend fun clearAll() {
        clears++
    }

    companion object {
        const val BACKFILL_ALL = 1_234
    }
}
