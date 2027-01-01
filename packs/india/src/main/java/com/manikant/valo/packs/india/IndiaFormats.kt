package com.manikant.valo.packs.india

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.regions.formats.Channel
import com.manikant.valo.domain.regions.formats.MessageFormat
import com.manikant.valo.domain.regions.formats.Shape

/**
 * India's 28 message formats, parsed without a model.
 *
 * **Synthetic formats (19)** (PLAN S2 "top 15 senders"): the 10 financial formats of the
 * catalogue's seen split, the 5 most frequent other transaction formats in the generator v1
 * inboxes (`upi_lite_spend_sms`, `wallet_debit_sms`, `card_upi_spend`, `upi_lite_topup_notif`,
 * `bank_debit_card_pos`), the IMPS debit and NEFT credit (`bank_imps_debit`,
 * `bank_salary_neft_credit`), so both legs of a transfer between the user's own accounts are read
 * without a statement, and a card spend abroad with its cross-currency markup (`card_spend_fx`,
 * `card_fx_markup`), the traveller's. Each pattern is the catalogue template
 * (`evals/formats/catalogue.json`) with its placeholders as named groups.
 *
 * **Real bank formats (9)**, seen on a real phone and matched only from that bank's sender code
 * ([BANK_FORMATS]): HDFC UPI debits, HDFC and Axis credit card spends, card bill payments
 * received, HDFC NACH debits and Axis card cashback. Their text after the last field ("Not You?
 * Call …", "value Date …") varies, so it is matched loosely; every field before it is literal.
 *
 * Everything else must match literally, so a format that drifts falls through to the learned
 * templates, the LLM or review instead of being misread.
 *
 * Group names: `amount`, `balance` (for a card, the available limit), `date`, `account` (last
 * four digits), `merchant`, `ref`; `mode` (UPI, IMPS, ATM, CHRG, INT.PD…) and `refund` feed the
 * kind; `currency` is the amount's ISO code when the message names one (a spend abroad), else the
 * amount is in rupees; `total`, `min`, `due` and `mandate` belong to notices.
 */
internal object IndiaFormats {

    private const val NUMBER = """\d[\d,]*(?:\.\d{1,2})?"""
    private const val AMOUNT = """(?<amount>$NUMBER)"""

    /** An ISO 4217 code printed before a foreign amount: checked by the parser after. */
    private const val CURRENCY = """(?<currency>[A-Z]{3})"""
    private const val BALANCE = """(?<balance>$NUMBER)"""
    private const val ACCOUNT = """[Xx*]{1,12}(?<account>\d{4})"""

    /** The other side's masked account in a transfer: printed, but not a field of the extraction. */
    private const val COUNTER_ACCOUNT = """[Xx*]{1,12}\d{4}"""

    /** ISO, numeric day-month-year, or day and month name with an optional year: checked by DateText after. */
    private const val DATE_SHAPES = """\d{4}-\d{2}-\d{2}|\d{1,2}[-/]\d{1,2}[-/]\d{2,4}|""" +
        """\d{1,2}[ -]?[A-Za-z]{3,9}(?:[ -]\d{2,4}|\d{2})?"""
    private const val DATE = """(?<date>$DATE_SHAPES)"""
    private const val REF = """(?<ref>[A-Za-z0-9]+)"""
    private const val MERCHANT = """(?<merchant>[^\n]+?)"""
    private const val VPA = """(?<merchant>[^\s@]+@[^\s@]+?)"""
    private const val NAME = """[^\n]+?"""
    private const val PHONE = """[0-9+ -]+"""
    private const val MODE = """(?<mode>[A-Z][A-Z.-]*?)"""

    private fun debit(kind: TxnKind = TxnKind.PURCHASE) = Shape.Transaction(Direction.DEBIT) { kind }

    private fun credit(kind: TxnKind = TxnKind.INCOME) = Shape.Transaction(Direction.CREDIT) { kind }

    /**
     * The kind a payment-rail label gives away (`INT.PD`, `UPI-REV`, `ATM`, `CHRG`), else [default].
     * A NACH debit to a lender is a loan instalment, as in the banks' own NACH alerts.
     */
    private fun byMode(direction: Direction, default: TxnKind) = Shape.Transaction(direction) { groups ->
        val mode = groups["mode"]?.uppercase()
        when {
            direction == Direction.DEBIT && mode == NACH && groups["merchant"]?.let(::isLender) == true -> TxnKind.EMI
            else -> MODE_KINDS[mode] ?: default
        }
    }

    val ALL: List<MessageFormat> by lazy { SYNTHETIC_FORMATS + BANK_FORMATS }

    /** The kind a printed rail or mode label gives away. */
    val MODE_KINDS = mapOf(
        "INT.PD" to TxnKind.INTEREST,
        "UPI-REV" to TxnKind.REVERSAL,
        "ATM" to TxnKind.ATM_WITHDRAWAL,
        "CHRG" to TxnKind.FEE,
    )

    private val SYNTHETIC_FORMATS: List<MessageFormat> = listOf(
        MessageFormat(
            "bank_upi_debit_a",
            Channel.SMS,
            debit(),
            """Rs\.$AMOUNT debited from $NAME A/c $ACCOUNT on $DATE to VPA $VPA\. UPI Ref No $REF\. """ +
                """Avl Bal Rs\.$BALANCE\. Not you\? Call $PHONE""",
        ),
        MessageFormat(
            "bank_credit_a",
            Channel.SMS,
            byMode(Direction.CREDIT, TxnKind.INCOME),
            """[A-Za-z ]+: A/c $ACCOUNT credited with INR $AMOUNT on $DATE by $MODE(?: from $MERCHANT)?\. """ +
                """Ref $REF\. Avl Bal INR $BALANCE""",
        ),
        MessageFormat(
            "bank_debit_generic_a",
            Channel.SMS,
            byMode(Direction.DEBIT, TxnKind.PURCHASE),
            """Dear Customer, your A/c $ACCOUNT is debited for Rs $AMOUNT on $DATE \d{2}:\d{2} towards """ +
                """$MODE(?:/$MERCHANT)?\. Ref: $REF\. Bal: Rs $BALANCE -$NAME""",
        ),
        MessageFormat(
            "card_spend_a",
            Channel.SMS,
            debit(),
            """INR $AMOUNT spent on $NAME Credit Card $ACCOUNT at $MERCHANT on $DATE:\d{2}:\d{2}:\d{2}\. """ +
                """Avl Lmt: INR $BALANCE\. Not you\? Call $PHONE""",
        ),
        MessageFormat(
            "card_credit_a",
            Channel.SMS,
            Shape.Transaction(Direction.CREDIT) { if (it["refund"] != null) TxnKind.REFUND else TxnKind.INCOME },
            """Rs\.$AMOUNT credited to your $NAME Credit Card $ACCOUNT on $DATE""" +
                """(?<refund> as refund from $MERCHANT)?\. Avl Lmt Rs\.$BALANCE""",
        ),
        MessageFormat(
            "card_statement_a",
            Channel.SMS,
            Shape.CardStatement,
            """$NAME Credit Card $ACCOUNT statement generated\. Total Amt Due: Rs\.(?<total>$NUMBER)\. """ +
                """Min Amt Due: Rs\.(?<min>$NUMBER)\. Payment Due Date: (?<due>$DATE_SHAPES)\. """ +
                """Pay on time to avoid charges\.""",
        ),
        MessageFormat(
            "upi_app_paid_notif_a",
            Channel.APP,
            debit(),
            """Payment successful\n₹$AMOUNT paid to (?<merchant>[^\n]+)\nFrom $NAME · UPI Ref $REF""",
        ),
        MessageFormat(
            "bank_upi_failed_a",
            Channel.SMS,
            debit(TxnKind.FAILED),
            """UPI txn of Rs $AMOUNT from A/c $ACCOUNT to $MERCHANT on $DATE has FAILED\. Ref $REF\. """ +
                """Amount debited, if any, will be reversed within \d+ working days\. -\S+""",
        ),
        MessageFormat(
            "bnpl_spend_notif_a",
            Channel.APP,
            debit(),
            """[^\n:]+: ₹$AMOUNT paid at $MERCHANT on $DATE\. Your bill so far: ₹$NUMBER""",
        ),
        MessageFormat(
            "mandate_predebit_a",
            Channel.SMS,
            Shape.UpcomingMandateDebit,
            """Reminder: Rs\.$AMOUNT will be debited from your $NAME (?:A/c|Card) $ACCOUNT """ +
                """on (?<due>$DATE_SHAPES) towards $MERCHANT under AutoPay mandate (?<mandate>[A-Za-z0-9]+)\. """ +
                """To stop, use your $NAME app\. -\S+""",
        ),
        MessageFormat(
            "upi_lite_spend_sms",
            Channel.SMS,
            debit(),
            """Paid Rs\.$AMOUNT to $MERCHANT using UPI Lite on $DATE\. UPI Lite bal Rs\.$BALANCE\. -\S+""",
        ),
        MessageFormat(
            "wallet_debit_sms",
            Channel.SMS,
            debit(),
            """Rs\.$AMOUNT paid to $MERCHANT from your $NAME Wallet on $DATE\. Txn ID $REF\. """ +
                """Wallet balance Rs\.$BALANCE""",
        ),
        MessageFormat(
            "card_upi_spend",
            Channel.SMS,
            debit(),
            """Rs $AMOUNT debited via UPI from your $NAME RuPay Credit Card $ACCOUNT to $VPA on $DATE\. """ +
                """UPI Ref $REF\. Avl limit Rs $BALANCE""",
        ),
        MessageFormat(
            "upi_lite_topup_notif",
            Channel.APP,
            credit(TxnKind.TOPUP),
            """₹$AMOUNT added to UPI Lite\nUPI Lite balance: ₹$BALANCE""",
        ),
        MessageFormat(
            "bank_debit_card_pos",
            Channel.SMS,
            debit(),
            """Your $NAME Debit Card $ACCOUNT was used for Rs\.$AMOUNT at $MERCHANT on $DATE \d{2}:\d{2}\. """ +
                """Avl Bal Rs\.$BALANCE\. Not you\? Call $PHONE""",
        ),
        MessageFormat(
            "bank_imps_debit",
            Channel.SMS,
            debit(),
            """IMPS: Rs\.$AMOUNT sent from A/c $ACCOUNT to $MERCHANT A/c $COUNTER_ACCOUNT on $DATE \d{2}:\d{2}\. """ +
                """IMPS Ref $REF\. Bal Rs\.$BALANCE""",
        ),
        MessageFormat(
            "bank_salary_neft_credit",
            Channel.SMS,
            credit(),
            """INR $AMOUNT credited to your A/c $ACCOUNT on $DATE via NEFT from $MERCHANT\. UTR $REF\. """ +
                """Avl Bal: INR $BALANCE""",
        ),
        MessageFormat(
            "card_spend_fx",
            Channel.SMS,
            debit(),
            """Intl txn: $CURRENCY $AMOUNT spent on $NAME Credit Card $ACCOUNT at $MERCHANT """ +
                """on $DATE:\d{2}:\d{2}:\d{2}\. Avl Lmt: INR $BALANCE\. Not you\? Call $PHONE""",
        ),
        MessageFormat(
            "card_fx_markup",
            Channel.SMS,
            debit(TxnKind.FEE),
            """Rs\.$AMOUNT charged to your $NAME Credit Card $ACCOUNT on $DATE towards $MERCHANT """ +
                """on an international transaction\.""",
        ),
    )

    private val HDFC = setOf("HDFCBK")
    private val AXIS = setOf("AXISBK")
    private val BOB_TXN = setOf("BOBTXN")
    private val BOB = setOf("BOBSMS")

    /** Whatever a format prints after its last field: a helpline, a "block" short code, a value date. */
    private const val TAIL = """(?:\s[\s\S]*)?"""
    private const val CARD_LAST4 = """(?:[Xx*]{1,12})?(?<account>\d{4})"""

    /** HDFC's deposit alert up to its narration, and from the balance on. */
    private const val HDFC_DEPOSIT = """Update! INR $AMOUNT deposited in HDFC Bank A/c $ACCOUNT on $DATE for """
    private const val HDFC_DEPOSIT_END = """\.\s*Avl bal INR $BALANCE\.$TAIL"""

    /** `2026-03-05:19:22:11`: the date is read, the time is only matched. */
    private const val ISO_STAMP = """(?<date>\d{4}-\d{2}-\d{2}):\d{2}:\d{2}:\d{2}"""

    private const val NACH = "NACH"

    /** Bank of Baroda's BOBTXN alert after its rail: the balance, the amount available and the stamp. */
    private const val BOB_TXN_END = """\. Total Bal:Rs\.$BALANCE\s*CR\. Avlbl Amt:Rs\.$NUMBER\($DATE [\d:]+\) """ +
        """- Bank of Baroda"""
    private const val BOB_TXN_ACCOUNT = """A/c \.{3}(?<account>\d{4})"""

    /**
     * A NACH payee that lends: the debit is a loan instalment. Banks print lenders' names cut
     * short ("… FIN LTD") or by their group name ("… CAPITAL LTD").
     */
    private val LENDER = Regex(
        """(?<![a-z])(?:finance|financial|fin|fincorp|finserv|capital|housing|home\s*loans?|loans?|lending)""" +
            """(?![a-z])""",
        RegexOption.IGNORE_CASE,
    )

    private fun isLender(payee: String): Boolean = LENDER.containsMatchIn(payee)

    private val nachDebit = Shape.Transaction(Direction.DEBIT) { groups ->
        if (groups["merchant"]?.let(::isLender) == true) TxnKind.EMI else TxnKind.PURCHASE
    }

    /** Real HDFC Bank, Axis Bank and Bank of Baroda formats (structure only; the tests use made-up values). */
    private val BANK_FORMATS: List<MessageFormat> = listOf(
        // A NEFT/RTGS/IMPS credit's narration is rail-IFSC-payer-beneficiary-reference: the payer is who paid.
        MessageFormat(
            "hdfc_deposit_transfer",
            Channel.SMS,
            credit(),
            HDFC_DEPOSIT + """(?:NEFT|RTGS|IMPS) Cr-[A-Za-z0-9]+-(?<merchant>[^-\n]+?)-[^-\n]+?-$REF""" +
                HDFC_DEPOSIT_END,
            HDFC,
        ),
        MessageFormat(
            "hdfc_deposit",
            Channel.SMS,
            credit(),
            HDFC_DEPOSIT + MERCHANT + HDFC_DEPOSIT_END,
            HDFC,
        ),
        MessageFormat(
            "hdfc_ach_autopay",
            Channel.SMS,
            nachDebit,
            """Auto Pay \(ACH Mandate\) Success: Rs\. ?$AMOUNT from HDFC Bank A/c $CARD_LAST4 To: $MERCHANT """ +
                """UMRN: ?[A-Za-z0-9]+$TAIL""",
            HDFC,
        ),
        // The time in brackets is only matched: the message's own time stands for the date.
        MessageFormat(
            "bob_upi_dr_cr",
            Channel.SMS,
            debit(),
            """Rs\.$AMOUNT Dr\. from A/C $ACCOUNT and Cr\. to $MERCHANT\. Ref:$REF\. """ +
                """AvlBal:Rs$BALANCE\([\d: ]+\)\.$TAIL""",
            BOB,
        ),
        MessageFormat(
            "hdfc_upi_sent",
            Channel.SMS,
            debit(),
            """Sent Rs\. ?$AMOUNT\s*\n\s*From HDFC Bank A/C $ACCOUNT\s*\n\s*To $MERCHANT\s*\n\s*On $DATE\s*\n\s*""" +
                """Ref (?<ref>\d{6,16})\s*\n\s*Not You\?$TAIL""",
            HDFC,
        ),
        MessageFormat(
            "hdfc_card_spent",
            Channel.SMS,
            debit(),
            """Spent Rs\. ?$AMOUNT On HDFC Bank Card $CARD_LAST4 At $MERCHANT On $ISO_STAMP\.\s*Not You\?$TAIL""",
            HDFC,
        ),
        MessageFormat(
            "hdfc_card_spent_b",
            Channel.SMS,
            debit(),
            """Rs\. ?$AMOUNT spent on HDFC Bank Card $CARD_LAST4 at $MERCHANT on $ISO_STAMP\.\s*Not U\?$TAIL""",
            HDFC,
        ),
        MessageFormat(
            "axis_card_spent",
            Channel.SMS,
            debit(),
            """Spent INR $AMOUNT\s+using Axis Bank Credit Card no\. $ACCOUNT on $DATE \d{2}:\d{2}:\d{2} IST """ +
                """at\s+$MERCHANT\.\s+Avl limit: INR $BALANCE\.?\s+Not you\?$TAIL""",
            AXIS,
        ),
        MessageFormat(
            "axis_card_spent_lines",
            Channel.SMS,
            debit(),
            """Spent\s*\nCard no\. $ACCOUNT\s*\nINR $AMOUNT\s*\n$DATE \d{2}:\d{2}:\d{2}\s*\n$MERCHANT\s*\n""" +
                """Avl Lmt INR $BALANCE$TAIL""",
            AXIS,
        ),
        MessageFormat(
            "axis_card_spent_c",
            Channel.SMS,
            debit(),
            """Spent INR $AMOUNT\s*\nAxis Bank Card no\. $ACCOUNT\s*\n$DATE \d{2}:\d{2}:\d{2} IST\s*\n""" +
                """$MERCHANT\s*\nAvl Limit: INR $BALANCE$TAIL""",
            AXIS,
        ),
        // The printed amount is reversed back onto the card: a reversal, as the model path reads it.
        MessageFormat(
            "hdfc_card_reversed",
            Channel.SMS,
            credit(TxnKind.REVERSAL),
            """Transaction Reversed!\s*On HDFC Bank CREDIT Card [Xx]{2}(?<account>\d{4}) Amt: Rs\.$AMOUNT """ +
                """By (?<merchant>.+?)(?:\s{2,}\d*)?\s+On $ISO_STAMP$TAIL""",
            HDFC,
        ),
        MessageFormat(
            "hdfc_credit_alert_vpa",
            Channel.SMS,
            credit(),
            """Credit Alert!\s*Rs\.$AMOUNT credited to HDFC Bank A/c $ACCOUNT on $DATE from VPA (?<merchant>\S+) """ +
                """\(UPI $REF\)$TAIL""",
            HDFC,
        ),
        // BOBTXN prints a UPI payment's reference (BOBSMS prints the same one, so the two merge) or an ACH payee.
        MessageFormat(
            "bob_txn_debit",
            Channel.SMS,
            nachDebit,
            """Rs\.$AMOUNT transferred from $BOB_TXN_ACCOUNT to:(?:UPI/$REF|ACHDR/$MERCHANT)$BOB_TXN_END""",
            BOB_TXN,
        ),
        MessageFormat(
            "bob_txn_credit_upi",
            Channel.SMS,
            credit(),
            """Rs\.$AMOUNT Credited to $BOB_TXN_ACCOUNT thru UPI/$REF by $MERCHANT$BOB_TXN_END""",
            BOB_TXN,
        ),
        MessageFormat(
            "bob_txn_credit_from",
            Channel.SMS,
            credit(),
            """Rs\.$AMOUNT Credited to $BOB_TXN_ACCOUNT from:$REF\s*$BOB_TXN_END""",
            BOB_TXN,
        ),
        MessageFormat(
            "bob_upi_debited_credited",
            Channel.SMS,
            debit(),
            """Rs $AMOUNT debited from A/C $ACCOUNT and credited to $MERCHANT UPI Ref:$REF\. """ +
                """Not you\? Call \d+ -BOB""",
            BOB,
        ),
        MessageFormat(
            "hdfc_card_payment_credited",
            Channel.SMS,
            credit(TxnKind.CARD_BILL_PAYMENT),
            """HDFC Bank Cardmember, (?:[A-Za-z]+ )?Payment of Rs\. ?$AMOUNT vide Ref# ?$REF was credited to """ +
                """your card ending (?<account>\d{4}) On (?<date>\d{1,2}/[A-Za-z]{3}/\d{4})(?:_[\s\S]*|\s[\s\S]*)?""",
            HDFC,
        ),
        MessageFormat(
            "hdfc_card_payment_received",
            Channel.SMS,
            credit(TxnKind.CARD_BILL_PAYMENT),
            """DEAR HDFCBANK CARDMEMBER, PAYMENT OF Rs\. ?$AMOUNT RECEIVED TOWARDS YOUR CREDIT CARD ENDING WITH """ +
                """(?<account>\d{4}) ON $DATE\.\s*YOUR AVAILABLE LIMIT IS R[Ss]\. ?$BALANCE\.?""",
            HDFC,
        ),
        MessageFormat(
            "axis_card_payment_received",
            Channel.SMS,
            credit(TxnKind.CARD_BILL_PAYMENT),
            """Payment of INR $AMOUNT has been received towards your Axis Bank Credit Card $ACCOUNT on $DATE""" +
                """(?:\s*-\s*Axis Bank)?\.?""",
            AXIS,
        ),
        MessageFormat(
            "hdfc_nach_debit",
            Channel.SMS,
            nachDebit,
            """PAYMENT ALERT!\s+INR $AMOUNT deducted from HDFC Bank A/C No\.? $CARD_LAST4 towards $MERCHANT """ +
                """UMRN: ?[A-Za-z0-9]+$TAIL""",
            HDFC,
        ),
        MessageFormat(
            "axis_card_cashback",
            Channel.SMS,
            credit(),
            """Congratulations! (?<merchant>Cashback) of INR $AMOUNT has been credited to your Axis Bank """ +
                """(?:$NAME )?Credit Card $ACCOUNT towards$TAIL""",
            AXIS,
        ),
    )
}
