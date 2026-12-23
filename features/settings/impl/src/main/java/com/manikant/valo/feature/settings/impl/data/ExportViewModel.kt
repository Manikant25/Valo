package com.manikant.valo.feature.settings.impl.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.portability.ExportOptions
import com.manikant.valo.core.data.portability.SpreadsheetExportRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** D-04, exporting. */
internal sealed interface ExportState {
    data object Idle : ExportState

    data object Exporting : ExportState

    data class Exported(val transactions: Long) : ExportState

    data object Failed : ExportState
}

internal class ExportViewModel(
    private val repository: SpreadsheetExportRepository,
    private val documents: DocumentStreams,
    private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val mutableState = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = mutableState.asStateFlow()

    /** Writes the export into the file the user just created at [uri]. */
    fun export(uri: String, options: ExportOptions) {
        if (mutableState.value == ExportState.Exporting) return
        mutableState.value = ExportState.Exporting
        viewModelScope.launch {
            mutableState.value = try {
                val out = withContext(ioDispatcher) { documents.openOutput(uri) }
                ExportState.Exported(repository.exportCsvZip(out, options).transactions)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                withContext(ioDispatcher) { documents.delete(uri) }
                ExportState.Failed
            }
        }
    }

    fun dismissResult() {
        if (mutableState.value != ExportState.Exporting) mutableState.value = ExportState.Idle
    }
}
