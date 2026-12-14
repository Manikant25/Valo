package com.manikant.valo.feature.home.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.data.home.InstrumentRef
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.ui.money.MoneyChannel
import com.manikant.valo.domain.engines.SpendChannel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import java.time.format.DateTimeFormatter

/** The money-map colour and icon of a *Spent* channel; transfers and UPI from an account share UPI's. */
internal val SpendChannel.moneyChannel: MoneyChannel
    get() = when (this) {
        SpendChannel.CREDIT_CARD -> MoneyChannel.Card
        SpendChannel.BNPL -> MoneyChannel.Bnpl
        SpendChannel.ACCOUNT -> MoneyChannel.Upi
        SpendChannel.DEBIT_CARD -> MoneyChannel.Debit
        SpendChannel.UPI_LITE_WALLET -> MoneyChannel.Wallet
        SpendChannel.CASH -> MoneyChannel.Cash
    }

internal val InstrumentType.moneyChannel: MoneyChannel
    get() = when (this) {
        InstrumentType.CREDIT_CARD -> MoneyChannel.Card
        InstrumentType.BNPL -> MoneyChannel.Bnpl
        InstrumentType.DEBIT_CARD -> MoneyChannel.Debit
        InstrumentType.UPI_LITE, InstrumentType.WALLET -> MoneyChannel.Wallet
        InstrumentType.CASH -> MoneyChannel.Cash
        InstrumentType.BANK_ACCOUNT, InstrumentType.UPI_HANDLE -> MoneyChannel.Upi
    }

/** The instrument's own name, or "Cash" for cash the ledger never named. */
@Composable
@ReadOnlyComposable
internal fun InstrumentRef.displayName(): String = label ?: stringResource(R.string.home_cash)

/** A category's name in the user's language; an unknown id is shown tidied up. */
@Composable
@ReadOnlyComposable
internal fun categoryName(categoryId: String): String = CATEGORY_NAMES[categoryId]?.let { stringResource(it) }
    ?: categoryId.replace('_', ' ').replaceFirstChar { it.uppercase() }

private val CATEGORY_NAMES = mapOf(
    "bills_utilities" to R.string.category_bills_utilities,
    "dining_out" to R.string.category_dining_out,
    "education" to R.string.category_education,
    "emi_loans" to R.string.category_emi_loans,
    "entertainment" to R.string.category_entertainment,
    "family_p2p" to R.string.category_family_p2p,
    "fees_interest" to R.string.category_fees_interest,
    "food_delivery" to R.string.category_food_delivery,
    "fuel" to R.string.category_fuel,
    "groceries" to R.string.category_groceries,
    "health" to R.string.category_health,
    "rent" to R.string.category_rent,
    "shopping" to R.string.category_shopping,
    "subscriptions" to R.string.category_subscriptions,
    "transport" to R.string.category_transport,
    "travel" to R.string.category_travel,
    "other" to R.string.category_other,
)

/** "11 Dec" in the user's language. */
@Composable
@ReadOnlyComposable
internal fun dayAndMonth(date: LocalDate): String = format(date, "d MMM")

/** "December" in the user's language (the standalone form, as a heading uses it). */
@Composable
@ReadOnlyComposable
internal fun monthName(date: LocalDate): String = format(date, "LLLL")

@Composable
@ReadOnlyComposable
private fun format(date: LocalDate, pattern: String): String {
    val locale = LocalConfiguration.current.locales[0]
    return DateTimeFormatter.ofPattern(pattern, locale).format(date.toJavaLocalDate())
}
