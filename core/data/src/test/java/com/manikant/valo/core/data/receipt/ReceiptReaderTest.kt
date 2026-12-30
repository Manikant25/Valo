package com.manikant.valo.core.data.receipt

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.quickadd.QuickAddDraft
import com.manikant.valo.core.database.ReceiptPhotoStore
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.ReceiptPhoto
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Clock
import kotlin.time.Instant

@RunWith(AndroidJUnit4::class)
class ReceiptReaderTest {

    private val now = Instant.parse("2026-12-30T10:00:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }
    private val photo = Uri.parse("content://valo.test/receipts/receipt1.jpg")

    /** Keeps photos in memory. */
    private class MemoryPhotoStore : ReceiptPhotoStore {
        val kept = mutableMapOf<String, Pair<ReceiptPhoto, ByteArray>>()
        override val photos = MutableStateFlow<List<ReceiptPhoto>>(emptyList())

        override suspend fun save(photo: ReceiptPhoto, image: ByteArray) {
            kept[photo.id] = photo to image
        }

        override suspend fun image(id: String): ByteArray? = kept[id]?.second

        override suspend fun delete(id: String) {
            kept.remove(id)
        }
    }

    private val photoStore = MemoryPhotoStore()

    private fun reader(text: ReceiptText) = DefaultReceiptReader(
        text = { text },
        homeCurrency = { Currency.INR },
        clock = clock,
        timeZone = { TimeZone.UTC },
    )

    @Test
    fun `a read receipt becomes a draft`() = runTest {
        val scan = reader(
            ReceiptText.Read(listOf("Kestrel Mart", "Date 28/12/2026", "Grand Total 110.52", "Paid by VISA ****")),
        ).read(photo)

        assertEquals(
            ReceiptScan.Draft(
                ReceiptDraft(
                    merchant = "Kestrel Mart",
                    amount = Money(11052, Currency.INR),
                    date = LocalDate(2026, 12, 28),
                    paidWith = InstrumentType.CREDIT_CARD,
                    amountGuessed = false,
                ),
            ),
            scan,
        )
    }

    @Test
    fun `no printed date means today, no total row means a guessed amount`() = runTest {
        val scan = reader(ReceiptText.Read(listOf("Corner Stall", "Tea 20.00", "Samosa 30.00"))).read(photo)
        val draft = (scan as ReceiptScan.Draft).draft
        assertEquals(LocalDate(2026, 12, 30), draft.date)
        assertTrue(draft.amountGuessed)
        assertEquals(InstrumentType.CASH, draft.paidWith)
    }

    @Test
    fun `a photo whose text isn't a receipt is said to be no receipt, not a draft`() = runTest {
        assertEquals(
            ReceiptScan.NotAReceipt,
            reader(ReceiptText.Read(listOf("KESTREL PARK", "Open 9 to 6"))).read(photo),
        )
        assertEquals(ReceiptScan.NotAReceipt, reader(ReceiptText.Read(listOf("i", "~", "ol"))).read(photo))
    }

    @Test
    fun `the reader's problems pass through`() = runTest {
        assertEquals(ReceiptScan.NoText, reader(ReceiptText.NoText).read(photo))
        assertEquals(ReceiptScan.Unavailable, reader(ReceiptText.Unavailable).read(photo))
        assertEquals(ReceiptScan.Failed, reader(ReceiptText.Failed).read(photo))
    }

    @Test
    fun `how it was paid comes from the receipt's words`() {
        assertEquals(InstrumentType.DEBIT_CARD, paidWith(listOf("DEBIT CARD xx1234")))
        assertEquals(InstrumentType.CREDIT_CARD, paidWith(listOf("Mastercard ****")))
        assertEquals(InstrumentType.CASH, paidWith(listOf("Tendered 500.00")))
    }

    @Test
    fun `a confirmed receipt saves through quick add, saying how it was paid`() = runTest {
        val saved = mutableListOf<QuickAddDraft>()
        QuickAddReceiptSaver(quickAdd = {
            saved += it
        }, photos = photoStore, compressor = { null }, clock = clock).save(
            ConfirmedReceipt(
                "Kestrel Mart",
                Money(11052, Currency.INR),
                LocalDate(2026, 12, 28),
                InstrumentType.DEBIT_CARD,
                "groceries",
            ),
        )

        val draft = saved.single()
        assertEquals(SourceType.QUICK_ADD, draft.message.sourceType)
        assertEquals("Receipt from Kestrel Mart: paid INR 110.52 by debit card for groceries", draft.message.body)
        with(draft.transaction) {
            assertEquals(TxnKind.PURCHASE, kind)
            assertEquals(Direction.DEBIT, direction)
            assertEquals(Money(11052, Currency.INR), amount)
            assertEquals(LocalDate(2026, 12, 28), date)
            assertEquals("Kestrel Mart", merchant)
            assertEquals(ParsedBy.USER, parsedBy)
            assertEquals(draft.message.id, rawMessageId)
        }
        assertEquals("groceries", draft.purpose)
    }

    @Test
    fun `a kept photo is compressed and stored under the receipt's message, after the payment`() = runTest {
        val saved = mutableListOf<QuickAddDraft>()
        val compressed = mutableListOf<Uri>()
        QuickAddReceiptSaver(
            quickAdd = { saved += it },
            photos = photoStore,
            compressor = {
                compressed += it
                byteArrayOf(7, 8)
            },
            clock = clock,
        ).save(
            ConfirmedReceipt(
                "Kestrel Mart",
                Money(23625, Currency.INR),
                LocalDate(2026, 12, 28),
                InstrumentType.DEBIT_CARD,
                note = null,
                keepPhoto = photo,
            ),
        )

        assertEquals(listOf(photo), compressed)
        val id = saved.single().message.id
        val (kept, image) = checkNotNull(photoStore.kept[id])
        assertEquals(
            ReceiptPhoto(id, now, "Kestrel Mart", Money(23625, Currency.INR), LocalDate(2026, 12, 28), bytes = 2),
            kept,
        )
        assertEquals(listOf<Byte>(7, 8), image.toList())
    }

    @Test
    fun `no photo is kept when the user said no, or when it can't be read`() = runTest {
        val receipt =
            ConfirmedReceipt(null, Money(500, Currency.INR), LocalDate(2026, 12, 28), InstrumentType.CASH, null)
        val saver = QuickAddReceiptSaver(quickAdd = {}, photos = photoStore, compressor = { null }, clock = clock)

        saver.save(receipt)
        saver.save(receipt.copy(keepPhoto = photo))

        assertTrue(photoStore.kept.isEmpty())
    }

    @Test
    fun `a big photo is scaled to 1600 on its long edge, a small one is left alone`() {
        assertEquals(1600 to 1200, scaledSize(4000, 3000, 1600))
        assertEquals(900 to 1600, scaledSize(2700, 4800, 1600))
        assertEquals(800 to 600, scaledSize(800, 600, 1600))
    }

    @Test
    fun `a receipt without a shop or note still reads as a sentence`() {
        val sentence = receiptSentence(
            ConfirmedReceipt(null, Money(500, Currency.USD), LocalDate(2026, 12, 28), InstrumentType.CASH, null),
        )
        assertEquals("Receipt: paid USD 5.00 by cash", sentence)
    }
}
