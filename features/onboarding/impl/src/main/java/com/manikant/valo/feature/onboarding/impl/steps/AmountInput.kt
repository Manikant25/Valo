package com.manikant.valo.feature.onboarding.impl.steps

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import java.math.BigDecimal

/**
 * An amount the user typed, in [currency]: digits with an optional decimal point and up to the
 * currency's minor digits; spaces and commas are ignored. `null` for anything else, zero or less.
 * (The same rule as Plan's goal editor.)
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
