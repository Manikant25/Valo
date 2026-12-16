package com.manikant.valo.core.database.mapper

import com.manikant.valo.core.common.money.Currency

/**
 * The currency stored with an amount, by ISO 4217 code. Every active ISO 4217 currency is known,
 * so a ledger may hold several; a code that isn't one means the row is corrupt, so reading it
 * fails loudly instead of guessing.
 */
internal fun currencyOf(code: String): Currency =
    Currency.forCode(code) ?: throw IllegalArgumentException("Unknown currency code in the database: $code")
