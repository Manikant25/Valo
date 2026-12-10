package com.manikant.valo.feature.debug.impl.statement

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.feature.debug.impl.ui.WHILE_SUBSCRIBED
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** How the user names the statement's instrument. */
internal enum class TargetMode {
    /** One the ledger found. */
    EXISTING,

    /** By the last 4 digits the statement prints. */
    BY_NUMBER,

    /** An account without a number the ledger may not know, such as pay later. */
    NEW,
}

/** What the user entered on the import screen. */
internal data class ImportForm(
    val file: PickedFile? = null,
    val mode: TargetMode = TargetMode.BY_NUMBER,
    val instrumentId: String? = null,
    val type: InstrumentType = InstrumentType.BANK_ACCOUNT,
    val issuer: String = "",
    /** Held only until the import runs; then cleared. */
    val password: String = "",
    val outcome: StatementImportOutcome? = null,
)

internal data class ImportUiState(
    val form: ImportForm = ImportForm(),
    val instruments: List<Instrument> = emptyList(),
    val pdfSupported: Boolean = true,
    val activity: Activity? = null,
) {
    val target: StatementTarget? get() = when (form.mode) {
        TargetMode.EXISTING -> instruments.firstOrNull { it.id == form.instrumentId }
            ?.let { StatementTarget.Existing(it.id, it.type) }

        TargetMode.BY_NUMBER -> StatementTarget.ByNumber(form.type, null)

        TargetMode.NEW -> form.issuer.trim().takeIf { it.isNotEmpty() }?.let { StatementTarget.New(form.type, it) }
    }

    val canImport: Boolean get() = form.file != null && target != null && activity == null

    /** Only a PDF can have a password. */
    val asksForPassword: Boolean get() = form.file?.isPdf == true

    /** The PDF asked for a password, or the one given didn't open it. */
    val needsPassword: Boolean get() {
        val problem = (form.outcome as? StatementImportOutcome.Failed)?.problem
        return problem == ImportProblem.NeedsPassword || problem == ImportProblem.WrongPassword
    }
}

/** A-05 Import statement, rough: pick a file and its instrument, give a password, see the result. */
internal class ImportViewModel(private val repository: PipelineRepository) : ViewModel() {

    private val form = MutableStateFlow(ImportForm())

    val uiState: StateFlow<ImportUiState> = combine(repository.state, form) { state, form ->
        ImportUiState(form, state.ledger.instruments, repository.pdfImportSupported, state.activity)
    }.stateIn(viewModelScope, WHILE_SUBSCRIBED, ImportUiState(pdfSupported = repository.pdfImportSupported))

    fun pick(file: PickedFile) = form.update { it.copy(file = file, outcome = null, password = "") }

    fun setMode(mode: TargetMode) = form.update { it.copy(mode = mode) }

    fun pickInstrument(id: String) = form.update { it.copy(mode = TargetMode.EXISTING, instrumentId = id) }

    fun setType(type: InstrumentType) = form.update { it.copy(type = type) }

    fun setIssuer(issuer: String) = form.update { it.copy(issuer = issuer) }

    fun setPassword(password: String) = form.update { it.copy(password = password) }

    fun import() {
        val state = uiState.value
        val file = state.form.file ?: return
        val target = state.target ?: return
        val password = state.form.password.takeIf { file.isPdf && it.isNotEmpty() }?.toCharArray()
        form.update { it.copy(password = "", outcome = null) }
        viewModelScope.launch {
            val outcome = repository.importStatement(file, password, target)
            form.update { it.copy(outcome = outcome) }
        }
    }
}
