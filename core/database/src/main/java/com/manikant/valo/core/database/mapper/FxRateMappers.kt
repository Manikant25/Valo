package com.manikant.valo.core.database.mapper

import com.manikant.valo.core.database.entity.FxRateEntity
import com.manikant.valo.core.model.fx.FxRate
import kotlinx.datetime.LocalDate

fun FxRate.toEntity(origin: String) = FxRateEntity(
    origin = origin,
    fromCurrency = from.code,
    toCurrency = to.code,
    day = date.toString(),
    numerator = numerator,
    denominator = denominator,
)

fun FxRateEntity.toModel(): FxRate =
    FxRate.of(currencyOf(fromCurrency), currencyOf(toCurrency), LocalDate.parse(day), numerator, denominator)
