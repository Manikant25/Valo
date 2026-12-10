package com.manikant.valo.domain.ingest

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.rawMessage
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** Small synthetic messages for the unit tests (fictional banks, as in the generator's world). */
object TestMessages {
    const val BANK = "VM-ZENBNK-T"
    val DAY: LocalDate = LocalDate(2026, 3, 20)

    fun at(time: String = "13:26:40"): Instant = Instant.parse("2026-03-20T$time+05:30")

    fun sms(body: String, sender: String = BANK, time: String = "13:26:40"): RawMessage =
        rawMessage(SourceType.SMS, sender, body, at(time))

    fun notification(body: String, app: String = "PayKite", time: String = "13:26:40"): RawMessage =
        rawMessage(SourceType.NOTIFICATION, app, body, at(time))

    fun inr(rupees: Long, paise: Long = 0): Money = Money(rupees * 100 + paise, Currency.INR)

    /** A UPI debit alert in the `bank_upi_debit_a` format. */
    fun upiDebit(
        amount: String,
        balance: String,
        ref: String = "607913128383",
        vpa: String = "tiffintrail.pay@zenora",
    ) = "Rs.$amount debited from Zenora Bank A/c XX8744 on 20-03-26 to VPA $vpa. UPI Ref No $ref. " +
        "Avl Bal Rs.$balance. Not you? Call 1800-555-0101"

    fun extraction(
        message: RawMessage,
        amount: Money,
        direction: Direction = Direction.DEBIT,
        kind: TxnKind = TxnKind.PURCHASE,
        accountLast4: String? = null,
        merchant: String? = null,
        refNo: String? = null,
        balance: Money? = null,
        date: LocalDate? = null,
        parsedBy: ParsedBy = ParsedBy.LLM,
        confidence: Float = 0.8f,
    ) = ExtractedTransaction(
        message.id, kind, amount, direction, accountLast4, merchant, refNo, balance, date, parsedBy, confidence,
    )
}
