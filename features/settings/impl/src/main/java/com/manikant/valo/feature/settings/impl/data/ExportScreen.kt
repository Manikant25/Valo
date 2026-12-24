package com.manikant.valo.feature.settings.impl.data

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.data.portability.ExportOptions
import com.manikant.valo.core.data.portability.ExportRange
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.settings.impl.R
import org.koin.compose.viewmodel.koinViewModel
import java.text.NumberFormat
import java.time.LocalDate

/** D-04, export to a spreadsheet: range and options, the "not encrypted" warning, then "save as". */
@Composable
internal fun ExportScreenRoute(onBack: () -> Unit, viewModel: ExportViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var options by remember { mutableStateOf(ExportOptions()) }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(EXPORT_MIME_TYPE)) { uri ->
        if (uri != null) viewModel.export(uri.toString(), options)
    }
    val fileName = stringResource(R.string.export_file_name, LocalDate.now().toString())
    ExportScreen(
        state = state,
        onBack = onBack,
        onExport = {
            options = it
            saveAs.launch(fileName)
        },
        onDismissResult = viewModel::dismissResult,
    )
}

@Composable
internal fun ExportScreen(
    state: ExportState,
    onBack: () -> Unit,
    onExport: (ExportOptions) -> Unit,
    onDismissResult: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var range by rememberSaveable { mutableStateOf(ExportRange.EVERYTHING) }
    var transfers by rememberSaveable { mutableStateOf(false) }
    var notes by rememberSaveable { mutableStateOf(true) }
    ValoScaffold(
        title = stringResource(R.string.export_title),
        onBack = onBack,
        modifier = modifier.testTag(EXPORT_TEST_TAG),
    ) { padding ->
        FormColumn(Modifier.padding(padding)) {
            Text(stringResource(R.string.export_intro), style = ValoTheme.typography.bodyMd)
            Caption(stringResource(R.string.export_range))
            Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
                RANGES.forEach { (value, label) ->
                    FilterChip(selected = range == value, onClick = {
                        range = value
                    }, label = { Text(stringResource(label)) })
                }
            }
            OptionSwitch(
                stringResource(R.string.export_transfers),
                stringResource(R.string.export_transfers_body),
                transfers,
            ) {
                transfers = it
            }
            OptionSwitch(stringResource(R.string.export_notes), null, notes) { notes = it }
            Banner(
                title = stringResource(R.string.export_warning_title),
                message = stringResource(R.string.export_warning),
                tone = StatusTone.Caution,
            )
            when (state) {
                ExportState.Exporting -> Working(stringResource(R.string.export_exporting))

                is ExportState.Exported -> Banner(
                    title = stringResource(R.string.export_done_title),
                    message = stringResource(
                        R.string.export_done,
                        NumberFormat.getIntegerInstance().format(state.transactions),
                    ),
                    tone = StatusTone.Positive,
                    onDismiss = onDismissResult,
                )

                ExportState.Failed -> Banner(
                    message = stringResource(R.string.export_failed),
                    tone = StatusTone.Critical,
                    onDismiss = onDismissResult,
                )

                ExportState.Idle -> Unit
            }
            ValoButton(
                onClick = {
                    onExport(ExportOptions(range = range, includeTransfers = transfers, includeNotes = notes))
                },
                enabled = state != ExportState.Exporting,
                modifier = Modifier.fillMaxWidth().testTag(EXPORT_SAVE_TAG),
            ) { Text(stringResource(R.string.export_save)) }
        }
    }
}

@Composable
private fun OptionSwitch(title: String, body: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = ValoTheme.typography.bodyMd)
            if (body != null) Caption(body)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private val RANGES = listOf(
    ExportRange.EVERYTHING to R.string.export_range_everything,
    ExportRange.THIS_YEAR to R.string.export_range_this_year,
    ExportRange.LAST_MONTH to R.string.export_range_last_month,
)

internal const val EXPORT_MIME_TYPE = "application/zip"

const val EXPORT_TEST_TAG = "export"
const val EXPORT_SAVE_TAG = "export_save"

@ValoPreviews
@Composable
private fun ExportScreenPreview() {
    ValoPreviewTheme { ExportScreen(state = ExportState.Idle, onBack = {}, onExport = {}, onDismissResult = {}) }
}
