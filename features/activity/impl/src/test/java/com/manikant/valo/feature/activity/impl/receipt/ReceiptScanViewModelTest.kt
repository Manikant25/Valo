package com.manikant.valo.feature.activity.impl.receipt

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.receipt.ConfirmedReceipt
import com.manikant.valo.core.data.receipt.ReceiptDraft
import com.manikant.valo.core.data.receipt.ReceiptScan
import com.manikant.valo.core.model.InstrumentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ReceiptScanViewModelTest {

    private val today = LocalDate(2026, 12, 30)
    private val photo = Uri.parse("content://valo.test/receipts/receipt1.jpg")
    private var scan: ReceiptScan = ReceiptScan.NoText
    private val read = mutableListOf<Uri>()
    private val saved = mutableListOf<ConfirmedReceipt>()
    private val discarded = mutableListOf<Uri>()
    private lateinit var viewModel: ReceiptScanViewModel

    private val state get() = viewModel.state.value
    private val form get() = checkNotNull(state.form)

    private val draft = ReceiptDraft(
        merchant = "Kestrel Mart",
        amount = Money(11052, Currency.INR),
        date = LocalDate(2026, 12, 28),
        paidWith = InstrumentType.DEBIT_CARD,
        amountGuessed = false,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel = ReceiptScanViewModel(
            reader = {
                read += it
                scan
            },
            saver = { saved += it },
            homeCurrency = { Currency.INR },
            today = { today },
            discard = { discarded += it },
        )
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a read photo becomes an editable draft`() {
        scan = ReceiptScan.Draft(draft)
        viewModel.onPhoto(photo, taken = false)

        assertEquals(ReceiptStep.EDIT, state.step)
        assertEquals(
            ReceiptForm("Kestrel Mart", "110.52", "INR", LocalDate(2026, 12, 28), InstrumentType.DEBIT_CARD),
            form,
        )
        assertTrue(form.canSave)
    }

    @Test
    fun `a camera photo stays until the receipt is saved, then is deleted`() {
        scan = ReceiptScan.Draft(draft)
        viewModel.onPhoto(photo, taken = true)
        assertTrue(discarded.isEmpty())

        viewModel.onSave()
        viewModel.onKeepPhoto(false)
        assertEquals(listOf(photo), discarded)
    }

    @Test
    fun `a camera photo is deleted when another scan starts or the photo can't be read`() {
        scan = ReceiptScan.Draft(draft)
        viewModel.onPhoto(photo, taken = true)
        viewModel.onScanAnother()
        assertEquals(listOf(photo), discarded)

        scan = ReceiptScan.NoText
        viewModel.onPhoto(photo, taken = true)
        assertEquals(listOf(photo, photo), discarded)
    }

    @Test
    fun `a picked photo is never deleted`() {
        scan = ReceiptScan.Draft(draft)
        viewModel.onPhoto(photo, taken = false)
        viewModel.onSave()
        viewModel.onKeepPhoto(true)
        assertTrue(discarded.isEmpty())
    }

    @Test
    fun `save on a draft from a photo asks to keep it, every time`() {
        scan = ReceiptScan.Draft(draft)
        viewModel.onPhoto(photo, taken = false)

        viewModel.onSave()
        assertTrue(state.askKeepPhoto)
        assertTrue(saved.isEmpty())

        viewModel.onKeepPhoto(true)
        assertFalse(state.askKeepPhoto)
        assertEquals(photo, saved.single().keepPhoto)
        assertTrue(state.saved)
    }

    @Test
    fun `don't keep saves the receipt without the photo`() {
        scan = ReceiptScan.Draft(draft)
        viewModel.onPhoto(photo, taken = false)
        viewModel.onSave()
        viewModel.onKeepPhoto(false)
        assertNull(saved.single().keepPhoto)
    }

    @Test
    fun `dismissing the question saves nothing and keeps the draft`() {
        scan = ReceiptScan.Draft(draft)
        viewModel.onPhoto(photo, taken = false)
        viewModel.onSave()
        viewModel.onDismissKeepPhoto()
        assertFalse(state.askKeepPhoto)
        assertTrue(saved.isEmpty())
        assertEquals(ReceiptStep.EDIT, state.step)
    }

    @Test
    fun `a receipt filled in by hand has no photo to ask about`() {
        viewModel.onFillInByHand()
        viewModel.onAmountChange("40.00")
        viewModel.onSave()
        assertFalse(state.askKeepPhoto)
        assertNull(saved.single().keepPhoto)
    }

    @Test
    fun `backing out of the camera or picker changes nothing`() {
        viewModel.onPhoto(null, taken = true)
        assertEquals(ReceiptStep.CHOOSE, state.step)
        assertTrue(read.isEmpty())
    }

    @Test
    fun `every field can be edited before saving`() {
        scan = ReceiptScan.Draft(draft)
        viewModel.onPhoto(photo, taken = false)

        viewModel.onMerchantChange("Lotus Bakery")
        viewModel.onAmountChange("95.5")
        viewModel.onCurrencyChange("eur")
        viewModel.onDateChange(LocalDate(2026, 12, 27))
        viewModel.onPaidWithChange(InstrumentType.CASH)
        viewModel.onNoteChange(" bread ")
        viewModel.onSave()
        viewModel.onKeepPhoto(false)

        assertEquals(
            listOf(
                ConfirmedReceipt(
                    "Lotus Bakery",
                    Money(9550, Currency.EUR),
                    LocalDate(2026, 12, 27),
                    InstrumentType.CASH,
                    "bread",
                ),
            ),
            saved,
        )
        assertTrue(state.saved)
    }

    @Test
    fun `a wrong amount or currency code can't be saved`() {
        scan = ReceiptScan.Draft(draft)
        viewModel.onPhoto(photo, taken = false)

        viewModel.onAmountChange("abc")
        assertFalse(form.canSave)
        viewModel.onAmountChange("0")
        assertFalse(form.canSave)
        viewModel.onAmountChange("12.00")
        viewModel.onCurrencyChange("XQ1Z")
        assertEquals("XQZ", form.currency)
        assertFalse(form.canSave)
        viewModel.onSave()
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `a guessed amount is flagged until the user changes it`() {
        scan = ReceiptScan.Draft(draft.copy(amountGuessed = true))
        viewModel.onPhoto(photo, taken = false)
        assertTrue(form.amountGuessed)

        viewModel.onAmountChange("120.00")
        assertFalse(form.amountGuessed)
    }

    @Test
    fun `no amount read leaves the field empty in the home currency`() {
        scan = ReceiptScan.Draft(draft.copy(amount = null, merchant = null))
        viewModel.onPhoto(photo, taken = false)

        assertEquals("", form.amount)
        assertEquals("INR", form.currency)
        assertEquals("", form.merchant)
        assertFalse(form.canSave)
    }

    @Test
    fun `a photo with no text says so and offers filling in by hand`() {
        scan = ReceiptScan.NoText
        viewModel.onPhoto(photo, taken = false)
        assertEquals(ReceiptStep.CHOOSE, state.step)
        assertEquals(ReceiptProblem.NO_TEXT, state.problem)

        viewModel.onFillInByHand()
        assertEquals(ReceiptStep.EDIT, state.step)
        assertEquals(ReceiptForm(currency = "INR", date = today), form)
        assertNull(state.problem)
    }

    @Test
    fun `a photo that isn't a receipt says so, offers filling in by hand, and deletes a camera photo`() {
        scan = ReceiptScan.NotAReceipt
        viewModel.onPhoto(photo, taken = true)
        assertEquals(ReceiptStep.CHOOSE, state.step)
        assertEquals(ReceiptProblem.NOT_A_RECEIPT, state.problem)
        assertNull(state.form)
        assertEquals(listOf(photo), discarded)
    }

    @Test
    fun `a phone that can't read receipts and an unreadable photo each say so`() {
        scan = ReceiptScan.Unavailable
        viewModel.onPhoto(photo, taken = false)
        assertEquals(ReceiptProblem.UNAVAILABLE, state.problem)

        scan = ReceiptScan.Failed
        viewModel.onPhoto(photo, taken = false)
        assertEquals(ReceiptProblem.FAILED, state.problem)
    }

    @Test
    fun `save happens once`() {
        scan = ReceiptScan.Draft(draft)
        viewModel.onPhoto(photo, taken = false)
        viewModel.onSave()
        viewModel.onKeepPhoto(false)
        viewModel.onSave()
        viewModel.onKeepPhoto(true)
        assertEquals(1, saved.size)
    }

    @Test
    fun `plain amounts read the way they are typed`() {
        assertEquals("110.52", plainAmount(Money(11052, Currency.INR)))
        assertEquals("5.05", plainAmount(Money(505, Currency.USD)))
        assertEquals("1200", plainAmount(Money(1200, Currency.JPY)))
    }
}
