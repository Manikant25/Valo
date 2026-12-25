package com.manikant.valo.domain.ingest.text

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.CurrencyMarkers
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.PrintedCurrency
import com.manikant.valo.domain.regions.ActiveRegions

/**
 * The currency an amount in a message is in: the one printed next to it ([CurrencyMarkers]),
 * else the user's [home] currency. Never a fixed one: "You spent $42.10" is dollars on any phone.
 *
 * A marker several currencies share (`$`, `£`, `Rs`, `kr`) is settled by the user's own
 * currencies: the home currency, then the active region packs'. One that stays ambiguous reads as
 * no currency at all (`null`), so the reading goes to the user instead of storing a guess.
 */
class MessageCurrencies(val home: Currency, regions: ActiveRegions) {

    /** The user's own currencies, most trusted first. */
    val prefer: List<Currency> =
        (listOf(home) + regions.packs.mapNotNull { Currency.forCode(it.defaults.currencyCode) }).distinct()

    /** The currency of the number at [range] in [text]; `null` when its marker stays ambiguous. */
    fun at(text: String, range: IntRange): Currency? = when (val printed = CurrencyMarkers.read(text, range, prefer)) {
        is PrintedCurrency.Known -> printed.currency
        PrintedCurrency.Unmarked -> home
        is PrintedCurrency.Unresolved -> null
    }

    /**
     * [printed], an amount copied from [text] (by the model), as [Money] in the currency printed
     * with it: a marker in [printed] itself (`$42.10`), else next to where it stands in [text]
     * (its first place, or its [last] for a balance printed after the amount), else [home].
     * `null` when it isn't one amount or its currency stays ambiguous.
     */
    fun read(text: String, printed: String, gluedMarkers: List<Regex>, last: Boolean = false): Read {
        val value = printed.trim()
        val number = AmountText.number(value) ?: return Read.NotAnAmount
        val own = CurrencyMarkers.read(value, number.range, prefer)
        val currency = if (own != PrintedCurrency.Unmarked) {
            (own as? PrintedCurrency.Known)?.currency
        } else {
            val places = AmountText.positions(text, number.value, gluedMarkers)
            val place = if (last) places.lastOrNull() else places.firstOrNull()
            place?.let { at(text, it) } ?: home.takeIf { place == null }
        }
        // With a marker found, only the number is parsed: `$` isn't Canada's own symbol (CA$).
        val digits = if (own == PrintedCurrency.Unmarked) value else number.value
        return when {
            currency == null -> Read.Ambiguous
            else -> AmountText.parse(digits, currency)?.let { Read.Amount(it) } ?: Read.NotAnAmount
        }
    }

    /** What [read] made of one printed amount. */
    sealed interface Read {
        data class Amount(val money: Money) : Read

        data object NotAnAmount : Read

        /** Printed with a marker several currencies share, none of them the user's. */
        data object Ambiguous : Read
    }
}
