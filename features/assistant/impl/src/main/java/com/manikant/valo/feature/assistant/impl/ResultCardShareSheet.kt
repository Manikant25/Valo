package com.manikant.valo.feature.assistant.impl

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.ui.share.ShareChartSheet
import java.util.Locale

/**
 * D-05 for a result card: the share sheet with the card drawn as a picture. Amounts are hidden
 * until the user shows them (privacy mode while drawing); merchant, payee and account names are
 * replaced by "Name 1", "Account 1"… until shown. The card's buttons and list view stay out.
 */
@Composable
internal fun ResultCardShareSheet(card: ResultCard, onDismiss: () -> Unit) {
    val templates = mapOf(
        NameKind.Name to stringResource(R.string.assistant_share_name),
        NameKind.Account to stringResource(R.string.assistant_share_account),
        NameKind.Payment to stringResource(R.string.assistant_share_payment),
        NameKind.Payee to stringResource(R.string.assistant_share_payee),
    )
    ShareChartSheet(onDismiss = onDismiss, hasNames = card.hasNames) { options ->
        val shown = if (options.showNames) {
            card
        } else {
            card.withoutNames { kind, n -> templates.getValue(kind).format(Locale.getDefault(), n) }
        }
        ResultCardView(shown, forImage = true)
    }
}
