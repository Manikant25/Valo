package com.manikant.valo.feature.debug.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.fixture.FixtureTruth
import com.manikant.valo.core.data.fixture.TruthInstrument
import com.manikant.valo.core.data.fixture.TruthMonth
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.MessageOrigin
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.data.pipeline.MessageTrace
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.TxnSource
import com.manikant.valo.domain.ingest.Classification
import com.manikant.valo.domain.ingest.review.ReviewItem
import com.manikant.valo.domain.ingest.review.ReviewReason
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlin.time.Instant

/** A tiny synthetic ledger: an account and a card, a purchase, a bill payment and income. Fictional names. */
object TestLedger {

    fun inr(rupees: Long) = Money(rupees * PAISE, Currency.INR)

    val account = instrument("acc", InstrumentType.BANK_ACCOUNT, "1111", "Kestrel ••1111")
    val card = instrument("card", InstrumentType.CREDIT_CARD, "2222", "Heron card ••2222")

    private fun instrument(id: String, type: InstrumentType, last4: String, label: String) =
        Instrument(id, type, "Kestrel Bank", last4, label, null, null, null, confirmedByUser = false)

    private fun at(day: Int, month: Int = 1) = Instant.parse("2026-%02d-%02dT10:00:00Z".format(month, day))

    private fun txn(
        id: String,
        instrument: String,
        kind: TxnKind,
        rupees: Long,
        direction: Direction,
        day: Int,
        month: Int,
        balance: Long?,
    ) = Transaction(
        id = id,
        instrumentId = instrument,
        kind = kind,
        amount = inr(rupees),
        direction = direction,
        occurredAt = at(day, month),
        merchantId = null,
        counterparty = null,
        categoryId = null,
        refNo = null,
        balanceAfter = balance?.let(::inr),
        confidence = 1f,
        note = null,
    )

    val purchase = txn("t1", "acc", TxnKind.PURCHASE, 500, Direction.DEBIT, 5, 1, balance = 9_500)
    val billDebit = txn("t2", "acc", TxnKind.CARD_BILL_PAYMENT, 1_000, Direction.DEBIT, 10, 1, balance = 8_500)
    val billCredit = txn("t3", "card", TxnKind.CARD_BILL_PAYMENT, 1_000, Direction.CREDIT, 10, 1, balance = null)

    /** Its printed balance is off: a message before it went missing. */
    val income = txn("t4", "acc", TxnKind.INCOME, 2_000, Direction.CREDIT, 2, 2, balance = 11_000)

    fun message(id: String, body: String, day: Int) = RawMessage(id, SourceType.SMS, "CP-KSTRBK-T", body, at(day))

    val purchaseMessage = message("m1", "Rs.500.00 debited from A/c XX1111", 5)
    val billMessage = message("m2", "Rs.1000.00 debited from A/c XX1111 to card", 10)
    val reviewMessage = message("m3", "IMPS of Rs.250.00 sent from A/c XX1111", 12)
    val otpMessage = message("m4", "123456 is your OTP", 12)

    private val transaction = Classification(MessageClass.TRANSACTION, "money-verb")

    val reading = ExtractedTransaction(
        "m1", TxnKind.PURCHASE, inr(500), Direction.DEBIT, "1111", null, null, inr(9_500), LocalDate(2026, 1, 5),
        ParsedBy.TEMPLATE, 0.95f,
    )

    val reviewItem = ReviewItem(reviewMessage, null, setOf(ReviewReason.NO_PARSER))

    val ledger = LedgerView(
        instruments = listOf(account, card),
        transactions = listOf(purchase, billDebit, billCredit, income),
        sources = listOf(
            TxnSource("t1", SourceType.SMS, "m1", ParsedBy.TEMPLATE),
            TxnSource("t2", SourceType.SMS, "m2", ParsedBy.TEMPLATE),
            TxnSource("t3", SourceType.STATEMENT, "s1#3", ParsedBy.STATEMENT),
            TxnSource("t4", SourceType.STATEMENT, "s1#4", ParsedBy.STATEMENT),
        ),
        links = listOf(TxnLink("t2", "t3", LinkType.TRANSFER_PAIR)),
        cycles = emptyList(),
        merchantNames = mapOf("t1" to "Udupi Tiffin House"),
        homeCurrency = Currency.INR,
        zone = TimeZone.of("Asia/Kolkata"),
    )

    /** Newest first, as the repository publishes them. */
    val traces = listOf(
        MessageTrace(
            otpMessage,
            MessageOutcome.DROPPED,
            Classification(MessageClass.OTP, "otp"),
            null,
            origin = MessageOrigin.FIXTURE,
        ),
        MessageTrace(
            reviewMessage,
            MessageOutcome.NEEDS_REVIEW,
            transaction,
            null,
            setOf(ReviewReason.NO_PARSER),
            origin = MessageOrigin.FIXTURE,
        ),
        MessageTrace(
            billMessage,
            MessageOutcome.ACCEPTED,
            transaction,
            reading.copy(rawMessageId = "m2"),
            origin = MessageOrigin.FIXTURE,
        ),
        MessageTrace(purchaseMessage, MessageOutcome.ACCEPTED, transaction, reading, origin = MessageOrigin.FIXTURE),
    )

    private val zero = Money.zero(Currency.INR)

    /** A persona whose January truth says ₹500 was spent and nothing else happened. */
    val truth = FixtureTruth(
        persona = "salaried",
        messageCount = 4,
        messagesByClass = mapOf("transaction" to 3, "otp" to 1),
        // One of the five is a cash spend nothing reported.
        transactionCount = 5,
        instruments = listOf(TruthInstrument("sal-acc", InstrumentType.BANK_ACCOUNT, "1111", "Kestrel Bank")),
        cycleCount = 0,
        statementCount = 0,
        months = listOf(
            TruthMonth(
                YearMonth(
                    2026,
                    1,
                ),
                inr(500), mapOf("other" to inr(500)), zero, inr(1_500), -inr(1_500), zero, emptyMap(), zero, emptyMap(),
            ),
            TruthMonth(
                YearMonth(
                    2026,
                    2,
                ),
                zero, emptyMap(), inr(2_000), zero, inr(2_000), zero, emptyMap(), zero, emptyMap(),
            ),
        ),
        reportedByMessages = 4,
    )

    val state = PipelineState(
        messages = traces,
        ledger = ledger,
        reviewQueue = listOf(reviewItem),
        fixture = truth,
    )

    private const val PAISE = 100L
}
