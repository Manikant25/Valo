package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.regions.ActiveRegions

/**
 * Words in merchant or payee text that give a debit's kind away when the parser only said
 * "purchase": `ZENO ATM BLR`, `SMS ALERT CHARGES`, `upilite@paykite`, `amber.bill@amber`.
 */
internal object KindCues {

    /** A load of a rail's stored-value balance (UPI Lite) or a wallet, and which one. */
    data class Topup(val type: InstrumentType, val provider: String)

    private val ATM = word("""atm|cash\s*wdl|cash\s*withdrawal""")
    private val INTEREST = word("""interest|int\.?\s*pd|finance\s+charges?""")
    private val FEE = word("""chrgs?|charges?|fees?|penalty|gst""")
    private val EMI = word("""emi|loan""")
    private val INCOME = word("""salary|sal\s+cr|payroll|stipend|pension|dividend|wages""")
    private val CARD_BILL = word("""credit\s*card|card\s*bill|cc\s*bill|cc\s*payment|card\s*payment""")
    private val CARD_BY_NUMBER = word("""card\s*(?:ending|no\.?|xx)|cardmember""")
    private val CASHBACK = word("""cash\s*back""")
    private val INVESTMENT = word(
        """mutual\s*funds?|systematic\s+investment|fixed\s+deposit|recurring\s+deposit|term\s+deposit|""" +
            """stock\s*broking|securities|investments?""",
    )
    private val WALLET_NAME = Regex("""^(.+?)\s+wallet$""", RegexOption.IGNORE_CASE)

    private val WALLET_VPA_PREFIXES = listOf("addmoney", "loadmoney")

    private fun word(pattern: String) = Regex("""(?<![a-z0-9])(?:$pattern)(?![a-z0-9])""", RegexOption.IGNORE_CASE)

    /**
     * A load of a stored-value balance or a wallet: a pack's balance by handle or name
     * (`upilite@paykite`, "UPI Lite"), `addmoney@pocketly`, "Pocketly Wallet". A balance named
     * without its app gets the rail's [com.manikant.valo.domain.regions.StoredValueRail.unnamedProvider].
     */
    fun topup(payee: String, regions: ActiveRegions): Topup? {
        val vpa = Counterparty.vpaParts(payee)
        val name = payee.trim()
        val named = regions.storedValues.firstOrNull { it.payeeName.matches(name) }
        return when {
            vpa != null -> topupVpa(vpa.first, vpa.second, regions)
            named != null -> Topup(InstrumentType.UPI_LITE, named.unnamedProvider)
            else -> WALLET_NAME.matchEntire(name)?.let { Topup(InstrumentType.WALLET, it.groupValues[1]) }
        }
    }

    private fun topupVpa(local: String, handle: String, regions: ActiveRegions): Topup? = when {
        regions.storedValues.any { rail -> rail.handlePrefixes.any(local::startsWith) } ->
            Topup(InstrumentType.UPI_LITE, handle)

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
     * A payee that names a card by its number or holder ("Card ending 4417", "card XX4417",
     * "Cardmember"): paying it is paying that card, as the extraction step reads it too.
     */
    fun namesCard(payee: String): Boolean = CARD_BY_NUMBER.containsMatchIn(payee)

    /**
     * An app an active pack says people pay card bills through. Paying it is a bill payment only
     * when a card credit of the same amount follows: the app takes other payments too.
     */
    fun isBillPayApp(payee: String, regions: ActiveRegions): Boolean {
        val vpa = Counterparty.vpaParts(payee)
        return regions.billPayApps.any { apps ->
            if (vpa ==
                null
            ) {
                apps.payeeName.matches(payee.trim())
            } else {
                vpa.first.split('.', '-', '_').firstOrNull() in
                    apps.handleTokens
            }
        }
    }

    /** A card credit the bank pays as a reward ("Cashback"): earned, neither a bill payment nor a refund. */
    fun isCashback(payer: String): Boolean = !Counterparty.isVpa(payer) && CASHBACK.containsMatchIn(payer)

    /** A payer whose words say the money is earned, never refunded: "ACME SALARY", "PENSION". */
    fun isIncome(payer: String): Boolean = !Counterparty.isVpa(payer) && INCOME.containsMatchIn(payer)

    /**
     * A payee that takes money into investments, or pays it back out (#294): the core's English
     * words ("Lumen Mutual Fund", "Fixed Deposit") or an active pack's fund houses, registrars,
     * exchanges and brokers. A UPI ID is read by its words (`lumenfund.iccl2@bank`).
     */
    fun isInvestment(payee: String, regions: ActiveRegions): Boolean {
        val text = Counterparty.vpaParts(payee)?.first
            ?.split('.', '-', '_')
            ?.joinToString(" ") { token -> token.trimEnd { it.isDigit() } }
            ?: payee
        return INVESTMENT.containsMatchIn(text) || regions.investmentPayees.any { it.containsMatchIn(text) }
    }

    /** The kind a debit printed as [payee] has, when the words alone settle it. Fees, interest and EMIs only. */
    fun charge(payee: String): TxnKind? = when {
        Counterparty.isVpa(payee) -> null
        INTEREST.containsMatchIn(payee) -> TxnKind.INTEREST
        FEE.containsMatchIn(payee) -> TxnKind.FEE
        EMI.containsMatchIn(payee) -> TxnKind.EMI
        else -> null
    }
}
