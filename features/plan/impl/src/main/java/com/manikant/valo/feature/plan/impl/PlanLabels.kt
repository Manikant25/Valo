package com.manikant.valo.feature.plan.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.domain.engines.Cadence
import com.manikant.valo.domain.engines.DueKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import java.math.BigDecimal
import java.time.format.DateTimeFormatter

/** A category's name; an unknown id is shown tidied up. */
@Composable
@ReadOnlyComposable
internal fun categoryName(categoryId: String): String = CATEGORY_NAMES[categoryId]?.let { stringResource(it) }
    ?: categoryId.replace('_', ' ').replaceFirstChar { it.uppercase() }

private val CATEGORY_NAMES = mapOf(
    "bills_utilities" to R.string.plan_category_bills_utilities,
    "dining_out" to R.string.plan_category_dining_out,
    "education" to R.string.plan_category_education,
    "emi_loans" to R.string.plan_category_emi_loans,
    "entertainment" to R.string.plan_category_entertainment,
    "family_p2p" to R.string.plan_category_family_p2p,
    "fees_interest" to R.string.plan_category_fees_interest,
    "food_delivery" to R.string.plan_category_food_delivery,
    "fuel" to R.string.plan_category_fuel,
    "groceries" to R.string.plan_category_groceries,
    "health" to R.string.plan_category_health,
    "rent" to R.string.plan_category_rent,
    "shopping" to R.string.plan_category_shopping,
    "subscriptions" to R.string.plan_category_subscriptions,
    "transport" to R.string.plan_category_transport,
    "travel" to R.string.plan_category_travel,
    "other" to R.string.plan_category_other,
)

/** "11 Dec" in the user's language. */
@Composable
@ReadOnlyComposable
internal fun dayAndMonth(date: LocalDate): String = format(date, "d MMM")

/** "11 Dec 2027" in the user's language. */
@Composable
@ReadOnlyComposable
internal fun fullDate(date: LocalDate): String = format(date, "d MMM yyyy")

/** "December 2026" in the user's language. */
@Composable
@ReadOnlyComposable
internal fun monthAndYear(date: LocalDate): String = format(date, "LLLL yyyy")

@Composable
@ReadOnlyComposable
private fun format(date: LocalDate, pattern: String): String {
    val locale = LocalConfiguration.current.locales[0]
    return DateTimeFormatter.ofPattern(pattern, locale).format(date.toJavaLocalDate())
}

/** "every month", "every 3 months", "every 28 days". */
@Composable
@ReadOnlyComposable
internal fun cadenceLabel(cadence: Cadence): String = when (cadence) {
    is Cadence.Months -> pluralStringResource(R.plurals.plan_every_months, cadence.months, cadence.months)
    is Cadence.Days -> pluralStringResource(R.plurals.plan_every_days, cadence.days, cadence.days)
}

@Composable
@ReadOnlyComposable
internal fun dueKindLabel(kind: DueKind): String = stringResource(
    when (kind) {
        DueKind.CARD_BILL -> R.string.plan_due_kind_card
        DueKind.BNPL_BILL -> R.string.plan_due_kind_bnpl
        DueKind.EMI -> R.string.plan_due_kind_emi
        DueKind.SUBSCRIPTION -> R.string.plan_due_kind_subscription
        DueKind.BILL -> R.string.plan_due_kind_bill
    },
)

/**
 * An amount the user typed, in [currency]: digits with an optional decimal point and up to the
 * currency's minor digits; spaces and commas are ignored. `null` for anything else, zero or less.
 */
internal fun parseAmount(text: String, currency: Currency): Money? = text
    .filterNot { it == ',' || it.isWhitespace() }
    .takeIf { AMOUNT.matches(it) }
    ?.toBigDecimalOrNull()
    ?.takeIf { it.scale() <= currency.minorDigits && it.signum() > 0 }
    ?.let { decimal ->
        runCatching { Money(decimal.multiply(BigDecimal.valueOf(currency.minorPerMajor)).longValueExact(), currency) }
            .getOrNull()
    }

/** The whole units of [amount] as the user would type them back ("1500", "12.5"). */
internal fun amountInput(amount: Money): String =
    BigDecimal.valueOf(amount.minor, amount.currency.minorDigits).stripTrailingZeros().toPlainString()

private val AMOUNT = Regex("""\d{1,13}(\.\d{0,4})?""")
