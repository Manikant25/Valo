package com.manikant.valo.feature.activity.impl.receipt

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyParser
import com.manikant.valo.core.data.receipt.ConfirmedReceipt
import com.manikant.valo.core.data.receipt.ReceiptDraft
import com.manikant.valo.core.data.receipt.ReceiptReader
import com.manikant.valo.core.data.receipt.ReceiptSaver
import com.manikant.valo.core.data.receipt.ReceiptScan
import com.manikant.valo.core.model.InstrumentType
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

internal enum class ReceiptStep {
    /** Take or choose a photo. */
    CHOOSE,

    /** The photo is being read on the phone. */
    READING,

    /** The draft, every field editable, then Save. */
    EDIT,
}

/** Why a photo gave no draft; the user can try another or fill it in by hand. */
internal enum class ReceiptProblem { NO_TEXT, NOT_A_RECEIPT, UNAVAILABLE, FAILED }

/** The draft as the user is editing it: text fields stay text until Save. */
internal data class ReceiptForm(
    val merchant: String = "",
    val amount: String = "",
    val currency: String,
    val date: LocalDate,
    val paidWith: InstrumentType = InstrumentType.CASH,
    val note: String = "",
    /** The amount is only the receipt's largest, not a printed total, and the user hasn't changed it. */
    val amountGuessed: Boolean = false,
) {
    /** The amount in the chosen currency, when both read and it is more than zero. */
    val money: Money? get() = currencyOrNull?.let { MoneyParser.parse(amount.trim(), it) }?.takeIf { it.minor > 0 }

    val currencyOrNull: Currency? get() = Currency.forCode(currency.trim().uppercase())

    val canSave: Boolean get() = money != null
}

internal data class ReceiptScanUiState(
    val step: ReceiptStep = ReceiptStep.CHOOSE,
    val form: ReceiptForm? = null,
    val problem: ReceiptProblem? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    /** Save was tapped on a draft from a photo: ask whether to keep the photo (owner: every time). */
    val askKeepPhoto: Boolean = false,
)

/**
 * Receipt scanning (#304, phase 2): a photo is read on the phone into a draft, the user edits any
 * field, and Save adds it to the ledger. Nothing is saved without the user's Save.
 *
 * Save on a draft from a photo first asks whether to keep the photo, every time (owner); a kept
 * photo is compressed and stored with the receipt. A photo taken for the scan stays in Valo's
 * cache until then and is deleted ([discard]) once the receipt is saved, another scan starts or
 * the screen goes; one picked from the gallery is the user's own and is left alone.
 */
@Suppress("TooManyFunctions") // One per field the user can edit, plus the photo, save and problems.
internal class ReceiptScanViewModel(
    private val reader: ReceiptReader,
    private val saver: ReceiptSaver,
    private val homeCurrency: suspend () -> Currency,
    private val today: () -> LocalDate,
    private val discard: (Uri) -> Unit,
) : ViewModel() {

    private val mutableState = MutableStateFlow(ReceiptScanUiState())
    val state: StateFlow<ReceiptScanUiState> = mutableState.asStateFlow()

    private var reading: Job? = null

    /** The photo the draft came from, and whether the camera took it for this scan. */
    private var photo: Uri? = null
    private var photoTaken = false

    /** A photo came back: [taken] by the camera for this scan, or picked. Null when the user backed out. */
    fun onPhoto(photo: Uri?, taken: Boolean) {
        if (photo == null) return
        reading?.cancel()
        forgetPhoto()
        this.photo = photo
        photoTaken = taken
        mutableState.update { it.copy(step = ReceiptStep.READING, problem = null) }
        reading = viewModelScope.launch {
            when (val scan = reader.read(photo)) {
                is ReceiptScan.Draft -> mutableState.update {
                    it.copy(step = ReceiptStep.EDIT, form = form(scan.draft), problem = null)
                }

                ReceiptScan.NoText -> fail(ReceiptProblem.NO_TEXT)

                ReceiptScan.NotAReceipt -> fail(ReceiptProblem.NOT_A_RECEIPT)

                ReceiptScan.Unavailable -> fail(ReceiptProblem.UNAVAILABLE)

                ReceiptScan.Failed -> fail(ReceiptProblem.FAILED)
            }
        }
    }

    /** "Fill in by hand": an empty draft in the home currency, dated today. */
    fun onFillInByHand() {
        forgetPhoto()
        viewModelScope.launch {
            val empty = ReceiptForm(currency = homeCurrency().code, date = today())
            mutableState.update { it.copy(step = ReceiptStep.EDIT, form = empty, problem = null) }
        }
    }

    fun onMerchantChange(text: String) = edit { it.copy(merchant = text) }

    /** An edited amount is the user's own: no longer a guess. */
    fun onAmountChange(text: String) = edit { it.copy(amount = text, amountGuessed = false) }

    fun onCurrencyChange(text: String) = edit {
        it.copy(currency = text.filter(Char::isLetter).take(CODE_LENGTH).uppercase())
    }

    fun onDateChange(date: LocalDate) = edit { it.copy(date = date) }

    fun onPaidWithChange(type: InstrumentType) = edit { it.copy(paidWith = type) }

    fun onNoteChange(text: String) = edit { it.copy(note = text) }

    /** Back to the photo choice, dropping the draft. */
    fun onScanAnother() {
        reading?.cancel()
        forgetPhoto()
        mutableState.value = ReceiptScanUiState()
    }

    override fun onCleared() = forgetPhoto()

    fun onDismissProblem() = mutableState.update { it.copy(problem = null) }

    /** Save: asks about the photo first when the draft came from one, else saves. */
    fun onSave() {
        val current = mutableState.value
        if (current.form?.money == null || current.saving || current.saved) return
        if (photo != null) mutableState.update { it.copy(askKeepPhoto = true) } else save(keep = false)
    }

    /** The answer to "Keep the receipt photo?"; the receipt is saved either way. */
    fun onKeepPhoto(keep: Boolean) {
        mutableState.update { it.copy(askKeepPhoto = false) }
        save(keep)
    }

    /** The question was dismissed: nothing is saved, the draft stays. */
    fun onDismissKeepPhoto() = mutableState.update { it.copy(askKeepPhoto = false) }

    /** Saves the edited draft once; the screen closes when it is in. */
    private fun save(keep: Boolean) {
        val current = mutableState.value
        val form = current.form?.takeUnless { current.saving || current.saved }
        val amount = form?.money ?: return
        mutableState.update { it.copy(saving = true) }
        viewModelScope.launch {
            saver.save(
                ConfirmedReceipt(
                    merchant = form.merchant.trim().ifEmpty { null },
                    amount = amount,
                    date = form.date,
                    paidWith = form.paidWith,
                    note = form.note.trim().ifEmpty { null },
                    keepPhoto = photo.takeIf { keep },
                ),
            )
            forgetPhoto()
            mutableState.update { it.copy(saving = false, saved = true) }
        }
    }

    private fun fail(problem: ReceiptProblem) {
        forgetPhoto()
        mutableState.update { it.copy(step = ReceiptStep.CHOOSE, problem = problem) }
    }

    /** Deletes the camera's photo for this scan, if any; a picked photo is only forgotten. */
    private fun forgetPhoto() {
        val taken = photo?.takeIf { photoTaken }
        photo = null
        photoTaken = false
        taken?.let(discard)
    }

    private fun edit(change: (ReceiptForm) -> ReceiptForm) =
        mutableState.update { state -> state.form?.let { state.copy(form = change(it)) } ?: state }

    private suspend fun form(draft: ReceiptDraft): ReceiptForm = ReceiptForm(
        merchant = draft.merchant.orEmpty(),
        amount = draft.amount?.let(::plainAmount).orEmpty(),
        currency = (draft.amount?.currency ?: homeCurrency()).code,
        date = draft.date,
        paidWith = draft.paidWith,
        amountGuessed = draft.amountGuessed,
    )

    private companion object {
        const val CODE_LENGTH = 3
    }
}

/** "110.52" for 11052 paise: the amount as the user would type it. */
internal fun plainAmount(money: Money): String {
    val currency = money.currency
    val major = money.minor / currency.minorPerMajor
    val minor = money.minor % currency.minorPerMajor
    return if (currency.minorDigits == 0) "$major" else "$major.${minor.toString().padStart(currency.minorDigits, '0')}"
}
