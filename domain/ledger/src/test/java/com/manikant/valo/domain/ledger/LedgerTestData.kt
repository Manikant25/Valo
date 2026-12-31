package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.time.Instant

val IST = TimeZone.of("Asia/Kolkata")

fun inr(paise: Long) = Money(paise, Currency.INR)

/** `"2026-01-05 10:00:30"` in India time. */
fun ist(at: String): Instant = LocalDateTime.parse(at.replace(' ', 'T')).toInstant(IST)

/** One captured message with its extracted fields; defaults describe a Zenora account debit by SMS. */
data class Msg(
    val id: String,
    val at: String,
    val paise: Long,
    val direction: Direction = Direction.DEBIT,
    val kind: TxnKind = TxnKind.PURCHASE,
    val last4: String? = "8744",
    val merchant: String? = null,
    val ref: String? = null,
    val date: LocalDate? = null,
    val source: SourceType = SourceType.SMS,
    val sender: String = "VM-ZENBNK-T",
    val body: String = "Rs debited from Zenora Bank A/c XX8744",
    /** The balance printed after it, in paise; `null` when none is. */
    val balance: Long? = null,
) {
    fun captured() = CapturedTransaction(
        RawMessage(id = id, sourceType = source, sender = sender, body = body, receivedAt = ist(at)),
        ExtractedTransaction(
            rawMessageId = id,
            kind = kind,
            amount = inr(paise),
            direction = direction,
            accountLast4 = last4,
            merchant = merchant,
            refNo = ref,
            balance = balance?.let(::inr),
            date = date,
            parsedBy = ParsedBy.TEMPLATE,
            confidence = 1f,
        ),
    )
}

/** A UPI app's notification for a payment: no last-4 digits, the instrument named in words. */
fun notification(id: String, at: String, paise: Long, from: String, merchant: String) = Msg(
    id = id,
    at = at,
    paise = paise,
    last4 = null,
    merchant = merchant,
    source = SourceType.NOTIFICATION,
    sender = "PayKite",
    body = "Payment successful\n₹ paid to $merchant\nFrom $from",
)

/** A credit card SMS. */
fun cardSms(id: String, at: String, paise: Long, merchant: String?, direction: Direction = Direction.DEBIT) = Msg(
    id = id,
    at = at,
    paise = paise,
    direction = direction,
    last4 = "8148",
    merchant = merchant,
    sender = "AX-KSTRBK-T",
    body = "INR spent on Kestrel Bank Credit Card XX8148",
)
