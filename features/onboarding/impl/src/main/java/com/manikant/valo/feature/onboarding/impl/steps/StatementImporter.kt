package com.manikant.valo.feature.onboarding.impl.steps

import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.data.pipeline.StatementTarget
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

    data class Imported(val lines: Int) : ImportStatus

    /** The PDF is locked: ask for its password and try again. */
    data class NeedsPassword(val file: PickedFile, val type: InstrumentType, val wrong: Boolean) : ImportStatus

    data class Failed(val problem: ImportProblem) : ImportStatus
}

/**
 * Imports a statement the user picked, as a bank account's or a card's, matched by the number it
 * prints. Shared by O-08 and C-04 Data sources; runs in its screen's [scope].
 */
internal class StatementImporter(private val pipeline: PipelineRepository, private val scope: CoroutineScope) {

    private val mutableStatus = MutableStateFlow<ImportStatus>(ImportStatus.Idle)
    val status: StateFlow<ImportStatus> = mutableStatus.asStateFlow()

    /** [password] is used once and then cleared. */
    fun import(file: PickedFile, type: InstrumentType, password: CharArray? = null) {
        mutableStatus.value = ImportStatus.Importing
        scope.launch {
            val outcome = pipeline.importStatement(file, password, StatementTarget.ByNumber(type, last4 = null))
            password?.fill(' ')
            mutableStatus.value = when (outcome) {
                is StatementImportOutcome.Imported -> ImportStatus.Imported(outcome.statement.lines)

                is StatementImportOutcome.NeedsAccount -> ImportStatus.Failed(ImportProblem.AccountNotFound)

                is StatementImportOutcome.Failed -> when (outcome.problem) {
                    ImportProblem.NeedsPassword -> ImportStatus.NeedsPassword(file, type, wrong = false)
                    ImportProblem.WrongPassword -> ImportStatus.NeedsPassword(file, type, wrong = true)
                    else -> ImportStatus.Failed(outcome.problem)
                }
            }
        }
    }

    fun dismiss() {
        mutableStatus.value = ImportStatus.Idle
    }
}
