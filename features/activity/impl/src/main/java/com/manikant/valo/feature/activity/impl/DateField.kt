package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toLocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.time.Instant

/**
 * A date the user picks from a calendar, never types: the field shows it in their language, and a
 * tap opens the date picker. Days after [latest] can't be picked (money not spent yet).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateField(
    date: LocalDate,
    onDate: (LocalDate) -> Unit,
    label: String,
    latest: LocalDate,
    modifier: Modifier = Modifier,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val shown = date.toJavaLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    // A read-only field doesn't take clicks itself: its presses open the picker.
    val presses = remember { MutableInteractionSource() }
    LaunchedEffect(presses) {
        presses.interactions.collect { if (it is PressInteraction.Release) picking = true }
    }
    OutlinedTextField(
        value = shown,
        onValueChange = {},
        readOnly = true,
        label = { Text(label) },
        singleLine = true,
        interactionSource = presses,
        modifier = modifier.testTag(ACTIVITY_DATE_FIELD_TEST_TAG),
    )
    if (picking) {
        // The picker counts days as UTC midnights.
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcDay(utcTimeMillis) <= latest

                override fun isSelectableYear(year: Int) = year <= latest.year
            },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onDate(utcDay(it)) }
                    picking = false
                }) { Text(stringResource(R.string.activity_date_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) { Text(stringResource(R.string.activity_date_cancel)) }
            },
        ) { DatePicker(state = state) }
    }
}

/** Keeps a picked day across configuration changes and process death. */
internal val LocalDateSaver: Saver<LocalDate, String> =
    Saver(save = { it.toString() }, restore = { LocalDate.parse(it) })

private fun utcDay(millis: Long): LocalDate = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.UTC).date

const val ACTIVITY_DATE_FIELD_TEST_TAG = "activity_date_field"
