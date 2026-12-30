package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.fx.FxRate
import java.math.BigDecimal
import java.math.RoundingMode

/** "1 EUR = 90 INR on 12 Dec, from your card's bill / set by you / a reference rate (approx.)". */
@Composable
internal fun RateLine(rate: FxRate, source: RateSource?) {
    Text(
        stringResource(
            when (source) {
                RateSource.BILL -> R.string.activity_detail_rate_bill
                RateSource.MANUAL -> R.string.activity_detail_rate_manual
                else -> R.string.activity_detail_rate_reference
            },
            rate.from.code,
            rate.plain(),
            rate.to.code,
            shortDate(rate.date),
        ),
        style = ValoTheme.typography.caption,
        color = ValoTheme.colors.content.tertiary,
        modifier = Modifier.testTag(ACTIVITY_RATE_LINE_TEST_TAG),
    )
}

/**
 * Set a rate (APP_SPEC A-02): 1 of the charged currency = how much at home, on the day the money
 * moved. It applies to every amount in that currency that day without a card-billed rate. A rate
 * the user set can be changed or removed.
 */
@Composable
internal fun RateEditor(fx: FxDetail, onSetRate: (String?) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val mine = fx.source == RateSource.MANUAL
    if (!editing) {
        // A card-billed rate is what the money cost: nothing to set.
        if (fx.source != RateSource.BILL) {
            TextButton(onClick = { editing = true }, modifier = Modifier.testTag(ACTIVITY_SET_RATE_TEST_TAG)) {
                Text(stringResource(if (mine) R.string.activity_rate_change else R.string.activity_rate_set))
            }
        }
        return
    }
    var text by rememberSaveable { mutableStateOf(fx.rate?.takeIf { mine }?.plain().orEmpty()) }
    val valid = text.toBigDecimalOrNull()?.let { it > BigDecimal.ZERO } == true
    val save = {
        if (valid) {
            onSetRate(text)
            editing = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        OutlinedTextField(
            value = text,
            onValueChange = { new -> text = new.filter { it.isDigit() || it == '.' }.take(MAX_RATE) },
            label = { Text(stringResource(R.string.activity_rate_label, fx.charged.currency.code, shortDate(fx.day))) },
            suffix = { Text(fx.home?.currency?.code ?: "") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier.fillMaxWidth().testTag(ACTIVITY_RATE_FIELD_TEST_TAG),
        )
        Text(
            stringResource(R.string.activity_rate_applies, fx.charged.currency.code, shortDate(fx.day)),
            style = ValoTheme.typography.caption,
            color = ValoTheme.colors.content.tertiary,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            TextButton(onClick = save, enabled = valid, modifier = Modifier.testTag(ACTIVITY_RATE_SAVE_TEST_TAG)) {
                Text(stringResource(R.string.activity_rate_save))
            }
            if (mine) {
                TextButton(onClick = {
                    onSetRate(null)
                    editing = false
                }) { Text(stringResource(R.string.activity_rate_remove)) }
            }
            TextButton(onClick = { editing = false }) { Text(stringResource(R.string.activity_date_cancel)) }
        }
    }
}

/** "90.1234": the rate as one unit of [FxRate.from] in [FxRate.to], up to four decimals. */
internal fun FxRate.plain(): String = BigDecimal.valueOf(numerator)
    .divide(BigDecimal.valueOf(denominator), RATE_DIGITS, RoundingMode.HALF_EVEN)
    .stripTrailingZeros().toPlainString()

private const val RATE_DIGITS = 4
private const val MAX_RATE = 14

const val ACTIVITY_RATE_LINE_TEST_TAG = "activity_rate_line"
const val ACTIVITY_SET_RATE_TEST_TAG = "activity_set_rate"
const val ACTIVITY_RATE_FIELD_TEST_TAG = "activity_rate_field"
const val ACTIVITY_RATE_SAVE_TEST_TAG = "activity_rate_save"
