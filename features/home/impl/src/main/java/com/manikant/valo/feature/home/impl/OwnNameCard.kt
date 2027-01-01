package com.manikant.valo.feature.home.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.data.home.OwnNameAsk
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.AmountText

/**
 * "Is ARJUN K MEHTA you?" (#294): a person the user paid who may be the user themselves, at a
 * bank Valo doesn't read. "Yes" makes every payment to the name a transfer to their own account,
 * not spending; "No" stops Valo asking. The amount is an [AmountText], so the privacy eye hides it.
 */
@Composable
internal fun OwnNameCard(question: OwnNameAsk, onAnswer: (String, Boolean) -> Unit, modifier: Modifier = Modifier) {
    HomeCard(modifier.testTag(OWN_NAME_CARD_TAG), pressable = false) {
        CardTitle(stringResource(R.string.home_own_name_title, question.name))
        Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            Caption(
                pluralStringResource(R.plurals.home_own_name_sent, question.payments, question.payments),
            )
            AmountText(amount = question.sent, style = ValoTheme.typography.caption)
        }
        Caption(
            stringResource(R.string.home_own_name_body),
            Modifier.padding(top = ValoTheme.spacing.xs),
        )
        Row(
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            ValoButton(
                onClick = { onAnswer(question.name, true) },
                modifier = Modifier.testTag(OWN_NAME_YES_TAG),
            ) { Text(stringResource(R.string.home_own_name_yes)) }
            ValoOutlinedButton(
                onClick = { onAnswer(question.name, false) },
                modifier = Modifier.testTag(OWN_NAME_NO_TAG),
            ) { Text(stringResource(R.string.home_own_name_no)) }
        }
    }
}

internal const val OWN_NAME_CARD_TAG = "home_own_name_card"
internal const val OWN_NAME_YES_TAG = "home_own_name_yes"
internal const val OWN_NAME_NO_TAG = "home_own_name_no"
