package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate

/**
 * A balance known for sure at the start of [date]: a statement's opening balance, a balance
 * message, a cash count the user entered. For cards and BNPL it is the amount owed (positive),
 * for everything else the amount held.
 */
data class BalanceAnchor(val instrumentId: String, val date: LocalDate, val balance: Money)
