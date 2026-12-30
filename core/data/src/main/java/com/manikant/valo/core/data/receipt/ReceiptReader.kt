package com.manikant.valo.core.data.receipt

import android.net.Uri
import com.manikant.valo.capture.quickadd.ReceiptParser
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.money.HomeCurrencySource
import com.manikant.valo.core.data.quickadd.QuickAddDraft
import com.manikant.valo.core.data.quickadd.QuickAddSaver
import com.manikant.valo.core.database.ReceiptPhotoStore
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.ReceiptPhoto
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.rawMessage
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/**
 * A receipt as first read, for the user to check and edit (#304, phase 2): every field may be
 * wrong or missing. [date] is today when none was printed.
 */
data class ReceiptDraft(
    val merchant: String?,
    val amount: Money?,
    val date: LocalDate,
    val paidWith: InstrumentType,
    /** The amount is only the receipt's largest, not one printed as a total: the screen says so. */
    val amountGuessed: Boolean,
)

sealed interface ReceiptScan {
    data class Draft(val draft: ReceiptDraft) : ReceiptScan

    /** The photo has no text the reader could make out. */
    data object NoText : ReceiptScan

    /** The photo has text, but it doesn't read like a receipt or bill (a sign, a page, a random photo). */
    data object NotAReceipt : ReceiptScan

    /** This phone can't read receipts (a 32-bit phone). */
    data object Unavailable : ReceiptScan

    /** The photo couldn't be opened or read. */
    data object Failed : ReceiptScan
}

/** Reads a receipt photo into a [ReceiptScan], on the phone only. */
fun interface ReceiptReader {
    suspend fun read(image: Uri): ReceiptScan
}

/**
 * What the user confirmed on the draft screen. [note] is what it was for, when they wrote one.
 * [keepPhoto] is the receipt's photo when the user chose to keep it (asked on every Save), else null.
 */
data class ConfirmedReceipt(
    val merchant: String?,
    val amount: Money,
    val date: LocalDate,
    val paidWith: InstrumentType,
    val note: String?,
    val keepPhoto: Uri? = null,
)

/** Saves a confirmed receipt to the ledger. */
fun interface ReceiptSaver {
    suspend fun save(receipt: ConfirmedReceipt)
}

/** [ReceiptReader] on the on-device text reader and [ReceiptParser]. */
internal class DefaultReceiptReader(
    private val text: ReceiptTextReader,
    private val homeCurrency: HomeCurrencySource,
    private val clock: Clock = Clock.System,
    private val timeZone: () -> TimeZone = TimeZone::currentSystemDefault,
) : ReceiptReader {

    override suspend fun read(image: Uri): ReceiptScan = when (val read = text.read(image)) {
        is ReceiptText.Read -> {
            val today = clock.now().toLocalDateTime(timeZone()).date
            val reading = ReceiptParser(homeCurrency.homeCurrency()).parse(read.rows, today)
            if (!reading.looksLikeReceipt) return ReceiptScan.NotAReceipt
            ReceiptScan.Draft(
                ReceiptDraft(
                    merchant = reading.merchant,
                    amount = reading.total,
                    date = reading.date ?: today,
                    paidWith = paidWith(read.rows),
                    amountGuessed = reading.total != null && !reading.totalLabelled,
                ),
            )
        }

        ReceiptText.NoText -> ReceiptScan.NoText

        ReceiptText.Unavailable -> ReceiptScan.Unavailable

        ReceiptText.Failed -> ReceiptScan.Failed
    }
}

/**
 * [ReceiptSaver] through quick add's path ([QuickAddSaver]): a receipt is something the user
 * added by hand. The message says how it was paid in words the ledger reads ("by debit card"),
 * so it lands on the right kind of instrument; cash is what quick add assumes otherwise.
 *
 * A photo the user chose to keep is compressed and stored under the receipt's message id, which
 * is also the payment's source. The payment is saved first: a photo that can't be read never
 * loses the receipt.
 */
internal class QuickAddReceiptSaver(
    private val quickAdd: QuickAddSaver,
    private val photos: ReceiptPhotoStore,
    private val compressor: ReceiptPhotoCompressor,
    private val clock: Clock = Clock.System,
) : ReceiptSaver {

    override suspend fun save(receipt: ConfirmedReceipt) {
        val message = rawMessage(SourceType.QUICK_ADD, SENDER, receiptSentence(receipt), clock.now())
        val transaction = ExtractedTransaction(
            rawMessageId = message.id,
            kind = TxnKind.PURCHASE,
            amount = receipt.amount,
            direction = Direction.DEBIT,
            accountLast4 = null,
            merchant = receipt.merchant,
            refNo = null,
            balance = null,
            date = receipt.date,
            parsedBy = ParsedBy.USER,
            confidence = CONFIRMED,
        )
        quickAdd.save(QuickAddDraft(message, transaction, receipt.merchant, receipt.note, receipt.paidWith))
        val image = receipt.keepPhoto?.let { compressor.compress(it) } ?: return
        photos.save(
            ReceiptPhoto(
                id = message.id,
                savedAt = message.receivedAt,
                merchant = receipt.merchant,
                amount = receipt.amount,
                date = receipt.date,
                bytes = image.size,
            ),
            image,
        )
    }

    private companion object {
        const val SENDER = "user"
        const val CONFIRMED = 1f
    }
}

/** "Receipt from Kestrel Mart: paid INR 110.52 by debit card for groceries". */
internal fun receiptSentence(receipt: ConfirmedReceipt): String = buildString {
    append(if (receipt.merchant.isNullOrBlank()) "Receipt" else "Receipt from ${receipt.merchant.trim()}")
    append(": paid ${plain(receipt.amount)} by ${paymentWords(receipt.paidWith)}")
    receipt.note?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" for $it") }
}

private fun plain(amount: Money): String {
    val currency = amount.currency
    val major = amount.minor / currency.minorPerMajor
    val minor = amount.minor % currency.minorPerMajor
    val fraction = if (currency.minorDigits == 0) "" else ".${minor.toString().padStart(currency.minorDigits, '0')}"
    return "${currency.code} $major$fraction"
}

private fun paymentWords(type: InstrumentType): String = when (type) {
    InstrumentType.CREDIT_CARD -> "credit card"
    InstrumentType.DEBIT_CARD -> "debit card"
    InstrumentType.WALLET -> "wallet"
    InstrumentType.BANK_ACCOUNT -> "bank account"
    InstrumentType.UPI_HANDLE, InstrumentType.UPI_LITE, InstrumentType.BNPL, InstrumentType.CASH -> "cash"
}

/**
 * How the receipt says it was paid: a card brand or "card" is a card (credit, the usual
 * receipt case; the user can change it), "cash" is cash; nothing printed means cash.
 */
internal fun paidWith(rows: List<String>): InstrumentType {
    val words = rows.joinToString(" ").lowercase()
    return when {
        DEBIT.containsMatchIn(words) -> InstrumentType.DEBIT_CARD
        CARD.containsMatchIn(words) -> InstrumentType.CREDIT_CARD
        else -> InstrumentType.CASH
    }
}

private val DEBIT = Regex("""\bdebit\s*card\b""")
private val CARD = Regex("""\b(card|visa|mastercard|amex|american\s*express|maestro|discover)\b""")
