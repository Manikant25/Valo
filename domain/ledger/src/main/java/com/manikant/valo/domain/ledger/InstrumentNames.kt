package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.domain.regions.ActiveRegions

/** Ids and placeholder labels for discovered instruments, until the user names them. */
internal object InstrumentNames {

    /** Instruments known by a provider (app, wallet, lender) rather than a number. */
    val PROVIDED_TYPES = setOf(
        InstrumentType.UPI_LITE,
        InstrumentType.WALLET,
        InstrumentType.BNPL,
        InstrumentType.UPI_HANDLE,
        InstrumentType.CASH,
    )

    /** Numbered instruments carry last-4 digits; anything else the text names is treated as an account. */
    fun numberedType(cue: InstrumentType?): InstrumentType = when (cue) {
        InstrumentType.CREDIT_CARD, InstrumentType.DEBIT_CARD -> cue
        else -> InstrumentType.BANK_ACCOUNT
    }

    /**
     * [issuer] is the SMS sender code. A bank an active pack names ([bankName]) gets its name and a
     * label the user would write ("Zenora Bank ••2235", "Zenora Card ••1049", and for a name that
     * already says bank, "Bank of Zenora ••2235"); any other keeps the code.
     */
    fun numbered(last4: String, type: InstrumentType, issuer: String?, bankName: String?): Instrument {
        val bank = bankName
        val namesBank = bank != null && BANK_WORD.containsMatchIn(bank)
        val what = when (type) {
            InstrumentType.CREDIT_CARD -> if (bank != null) "Card" else "Credit Card"
            InstrumentType.DEBIT_CARD -> "Debit Card"
            else -> if (bank == null) "A/c" else "Bank".takeUnless { namesBank }
        }
        return unconfirmed(
            id = "i-$last4",
            type = type,
            issuer = bank?.let { if (namesBank) it else "$it Bank" } ?: issuer,
            last4 = last4,
            label = listOfNotNull(bank ?: issuer, what, "••$last4").joinToString(" "),
        )
    }

    private val BANK_WORD = Regex("""\bBank\b""")

    /**
     * [provider] is the app or issuer key, or the UPI ID itself for a [InstrumentType.UPI_HANDLE].
     * For an account or card it must be [UNKNOWN]: a placeholder for one no message printed the number of.
     * [storedValueLabel] names a rail's stored-value balance, from the active packs.
     */
    fun provided(type: InstrumentType, provider: String, storedValueLabel: String): Instrument {
        require(type in PROVIDED_TYPES || provider == UNKNOWN) { "$type is known by its last-4 digits" }
        val label = when (type) {
            InstrumentType.UPI_LITE -> "$storedValueLabel ($provider)"
            InstrumentType.WALLET -> "$provider wallet"
            InstrumentType.BNPL -> "$provider Pay Later"
            InstrumentType.UPI_HANDLE -> provider
            InstrumentType.CASH -> "Cash"
            else -> "Unknown ${type.name.lowercase().replace('_', ' ')}"
        }
        val issuer = if (type == InstrumentType.CASH || type == InstrumentType.UPI_HANDLE) null else provider
        return unconfirmed(id = providedId(type, provider), type = type, issuer = issuer, last4 = null, label = label)
    }

    /** The key [provided] was built from, for instruments that came from storage as well as new ones. */
    fun providerOf(instrument: Instrument): String? = when (instrument.type) {
        InstrumentType.UPI_HANDLE -> instrument.label.lowercase()
        InstrumentType.CASH -> CASH
        else -> instrument.issuer?.let(Counterparty::compact)
    }

    private fun providedId(type: InstrumentType, provider: String): String = when (type) {
        InstrumentType.CASH -> "i-cash"
        InstrumentType.UPI_HANDLE -> "i-upi-$provider"
        else -> "i-${type.name.lowercase().replace('_', '-')}-$provider"
    }

    private fun unconfirmed(id: String, type: InstrumentType, issuer: String?, last4: String?, label: String) =
        Instrument(
            id = id,
            type = type,
            issuer = issuer,
            last4 = last4,
            label = label,
            fundedBy = null,
            statementDay = null,
            dueDay = null,
            confirmedByUser = false,
        )

    const val CASH = "cash"

    /** A stored-value balance's label when no active pack names one. */
    const val STORED_VALUE = "Stored value"

    /** What the active packs call a rail's stored-value balance ("UPI Lite"). */
    fun storedValueLabel(regions: ActiveRegions): String = regions.storedValues.firstOrNull()?.label ?: STORED_VALUE

    const val UNKNOWN = "unknown"
}
