package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.engines.DueKind
import com.manikant.valo.feature.alerts.impl.engine.DueAlert
import com.manikant.valo.feature.alerts.impl.engine.PaceAlert
import com.manikant.valo.feature.alerts.impl.engine.RefundAlert
import com.manikant.valo.feature.alerts.impl.engine.ScamAlert
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** Made-up alerts for previews and tests: synthetic names and amounts only. */
internal object AlertsPreviewData {
    private val at = Instant.parse("2026-03-14T09:00:00Z")

    val scam = ScamAlert("scam:m1", at, "scam-kyc", "VK-NOTABANK", SourceType.SMS)

    val pace = PaceAlert(
        id = "pace:food_delivery:2026-03-14",
        at = at,
        day = LocalDate(2026, 3, 14),
        category = "food_delivery",
        spent = Money.ofMajor(240, Currency.EUR),
        usual = Money.ofMajor(150, Currency.EUR),
    )

    val due = DueAlert(
        id = "due:CARD_BILL:card:Example Card:2026-03-16",
        at = at,
        label = "Example Card",
        dueKind = DueKind.CARD_BILL,
        dueDate = LocalDate(2026, 3, 16),
        amount = Money.ofMajor(420, Currency.EUR),
        daysLeft = 2,
    )

    val refund = RefundAlert(
        id = "refund:t1",
        at = at,
        transactionId = "t1",
        payee = "Corner Shop",
        amount = Money.ofMajor(35, Currency.EUR),
        failedOn = LocalDate(2026, 3, 7),
        daysWaiting = 7,
    )

    val inbox = listOf(
        InboxAlert(scam, read = false),
        InboxAlert(pace, read = false),
        InboxAlert(due, read = true),
        InboxAlert(refund, read = true),
    )
}
