package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind

/**
 * Words in merchant or payee text that give a debit's kind away when the parser only said
 * "purchase": `ZENO ATM BLR`, `SMS ALERT CHARGES`, `upilite@paykite`, `amber.bill@amber`.
 */
internal object KindCues {

    /** A load of UPI Lite or a wallet, and which one. */
    data class Topup(val type: InstrumentType, val provider: String?)

    private val ATM = word("""atm|cash\s*wdl|cash\s*withdrawal""")
    private val INTEREST = word("""interest|int\.?\s*pd|finance\s+charges?""")
    private val FEE = word("""chrgs?|charges?|fees?|penalty|gst""")
    private val EMI = word("""emi|loan""")
    private val INCOME = word("""salary|sal\s+cr|payroll|stipend|pension|dividend|wages""")
    private val CARD_BILL = word("""credit\s*card|card\s*bill|cc\s*bill|cc\s*payment|card\s*payment""")
    private val BILL_PAY_APP = word("""cred(?:\s*club)?""")
    private val CASHBACK = word("""cash\s*back""")
    private val UPI_LITE_NAME = word("""upi\s*lite""")
    private val WALLET_NAME = Regex("""^(.+?)\s+wallet$""", RegexOption.IGNORE_CASE)

    private val LITE_VPA_PREFIXES = listOf("upilite")
    private val WALLET_VPA_PREFIXES = listOf("addmoney", "loadmoney")

    private fun word(pattern: String) = Regex("""(?<![a-z0-9])(?:$pattern)(?![a-z0-9])""", RegexOption.IGNORE_CASE)

    /** A load of UPI Lite or a wallet: `upilite@paykite`, `addmoney@pocketly`, "UPI Lite", "Pocketly Wallet". */
    fun topup(payee: String): Topup? {
        val vpa = Counterparty.vpaParts(payee)
        val name = payee.trim()
        return when {
            vpa != null -> topupVpa(vpa.first, vpa.second)
            UPI_LITE_NAME.matches(name) -> Topup(InstrumentType.UPI_LITE, null)
            else -> WALLET_NAME.matchEntire(name)?.let { Topup(InstrumentType.WALLET, it.groupValues[1]) }
        }
    }

    private fun topupVpa(local: String, handle: String): Topup? = when {
        LITE_VPA_PREFIXES.any(local::startsWith) -> Topup(InstrumentType.UPI_LITE, handle)
        WALLET_VPA_PREFIXES.any(local::startsWith) -> Topup(InstrumentType.WALLET, handle)
        else -> null
    }

    fun isAtm(payee: String): Boolean = !Counterparty.isVpa(payee) && ATM.containsMatchIn(payee)

    /** A biller ID or name that pays a card bill: `amber.bill@amber`, "Kestrel Bank Credit Card". */
    fun isCardBill(payee: String): Boolean {
        val vpa = Counterparty.vpaParts(payee) ?: return CARD_BILL.containsMatchIn(payee)
        return vpa.first.split('.', '-', '_').any { it == "bill" || it.endsWith("cardbill") || it == "ccpay" }
    }

    /**
     * An app people pay card bills through ("CRED Club", `cred.club@axisb`). Paying it is a bill
     * payment only when a card credit of the same amount follows: the app takes other payments too.
     */
    fun isBillPayApp(payee: String): Boolean {
        val vpa = Counterparty.vpaParts(payee) ?: return BILL_PAY_APP.matches(payee.trim())
        return vpa.first.split('.', '-', '_').firstOrNull() == "cred"
    }

    /** A card credit the bank pays as a reward ("Cashback"): earned, neither a bill payment nor a refund. */
    fun isCashback(payer: String): Boolean = !Counterparty.isVpa(payer) && CASHBACK.containsMatchIn(payer)

    /** A payer whose words say the money is earned, never refunded: "ACME SALARY", "PENSION". */
    fun isIncome(payer: String): Boolean = !Counterparty.isVpa(payer) && INCOME.containsMatchIn(payer)

    /** The kind a debit printed as [payee] has, when the words alone settle it. Fees, interest and EMIs only. */
    fun charge(payee: String): TxnKind? = when {
        Counterparty.isVpa(payee) -> null
        INTEREST.containsMatchIn(payee) -> TxnKind.INTEREST
        FEE.containsMatchIn(payee) -> TxnKind.FEE
        EMI.containsMatchIn(payee) -> TxnKind.EMI
        else -> null
    }
}
