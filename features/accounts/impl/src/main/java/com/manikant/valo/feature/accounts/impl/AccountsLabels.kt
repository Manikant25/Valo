package com.manikant.valo.feature.accounts.impl

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.SourceType
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import java.time.format.DateTimeFormatter

@StringRes
internal fun InstrumentType.label(): Int = when (this) {
    InstrumentType.BANK_ACCOUNT -> R.string.accounts_type_bank_account
    InstrumentType.DEBIT_CARD -> R.string.accounts_type_debit_card
    InstrumentType.CREDIT_CARD -> R.string.accounts_type_credit_card
    InstrumentType.UPI_HANDLE -> R.string.accounts_type_upi_handle
    InstrumentType.UPI_LITE -> R.string.accounts_type_upi_lite
    InstrumentType.WALLET -> R.string.accounts_type_wallet
    InstrumentType.BNPL -> R.string.accounts_type_bnpl
    InstrumentType.CASH -> R.string.accounts_type_cash
}

@StringRes
internal fun AccountGroup.label(): Int = when (this) {
    AccountGroup.TO_CONFIRM -> R.string.accounts_group_to_confirm
    AccountGroup.BANK_ACCOUNTS -> R.string.accounts_group_bank_accounts
    AccountGroup.CARDS -> R.string.accounts_group_cards
    AccountGroup.UPI -> R.string.accounts_group_upi
    AccountGroup.WALLETS -> R.string.accounts_group_wallets
    AccountGroup.PAY_LATER -> R.string.accounts_group_pay_later
    AccountGroup.CASH -> R.string.accounts_group_cash
}

@StringRes
internal fun SourceType.label(): Int = when (this) {
    SourceType.SMS -> R.string.accounts_source_sms
    SourceType.NOTIFICATION -> R.string.accounts_source_notification
    SourceType.STATEMENT -> R.string.accounts_source_statement
    else -> R.string.accounts_source_manual
}

/** "11 Dec 2026" in the user's language. */
@Composable
@ReadOnlyComposable
internal fun shortDate(date: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    return DateTimeFormatter.ofPattern("d MMM yyyy", locale).format(date.toJavaLocalDate())
}
