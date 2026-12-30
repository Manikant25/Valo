package com.manikant.valo.feature.activity.impl.quickadd

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.quickadd.QuickAddDraft
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.rawMessage
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** The day previews treat as today. */
internal val PREVIEW_TODAY = LocalDate(2026, 12, 24)

/** A made-up sentence and its reading, for previews. */
internal const val PREVIEW_SENTENCE = "Gave 40 to Sam for lunch, cash"

internal fun previewDraft(): QuickAddDraft {
    val message = rawMessage(SourceType.QUICK_ADD, "user", PREVIEW_SENTENCE, Instant.parse("2026-12-24T09:30:00Z"))
    return QuickAddDraft(
        message = message,
        transaction = ExtractedTransaction(
            rawMessageId = message.id,
            kind = TxnKind.PURCHASE,
            amount = Money.ofMajor(PREVIEW_AMOUNT, Currency.USD),
            direction = Direction.DEBIT,
            accountLast4 = null,
            merchant = "Sam",
            refNo = null,
            balance = null,
            date = LocalDate.parse("2026-12-24"),
            parsedBy = ParsedBy.USER,
            confidence = PREVIEW_CONFIDENCE,
        ),
        counterparty = "Sam",
        purpose = "lunch",
        paidWith = InstrumentType.CASH,
    )
}

private const val PREVIEW_AMOUNT = 40L

/** As sure as a reading gets: a verb and one amount. */
private const val PREVIEW_CONFIDENCE = 0.9f
