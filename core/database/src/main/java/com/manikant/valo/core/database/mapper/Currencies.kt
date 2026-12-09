package com.manikant.valo.core.database.mapper

import com.manikant.valo.core.common.money.Currency

/**
 * The currencies the app knows, by ISO code. A stored code the app doesn't know means the data
 * came from a newer app version, so reading it fails loudly instead of guessing.
 */
internal fun currencyOf(code: String): Currency = when (code) {
    Currency.INR.code -> Currency.INR
    else -> throw IllegalArgumentException("Unknown currency code in the database: $code")
}
