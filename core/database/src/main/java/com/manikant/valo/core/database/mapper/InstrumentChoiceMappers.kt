package com.manikant.valo.core.database.mapper

import com.manikant.valo.core.database.entity.InstrumentChoiceEntity
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType

// Entity ⇄ :core:model for the user's instrument choices; the instrument's checks run on the way out.

fun InstrumentChoice.toEntity() = with(instrument) {
    InstrumentChoiceEntity(
        instrumentId = id,
        type = type.name,
        issuer = issuer,
        last4 = last4,
        label = label,
        fundedBy = fundedBy,
        statementDay = statementDay,
        dueDay = dueDay,
        confirmedByUser = confirmedByUser,
        mergedInto = mergedInto,
        notMine = notMine,
    )
}

fun InstrumentChoiceEntity.toModel() = InstrumentChoice(
    instrument = Instrument(
        id = instrumentId,
        type = InstrumentType.valueOf(type),
        issuer = issuer,
        last4 = last4,
        label = label,
        fundedBy = fundedBy,
        statementDay = statementDay,
        dueDay = dueDay,
        confirmedByUser = confirmedByUser,
    ),
    mergedInto = mergedInto,
    notMine = notMine,
)
