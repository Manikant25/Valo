package com.manikant.valo.domain.ingest.templates

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind

/** Where a format arrives: an SMS from a registered header, or an app notification. */
internal enum class Channel { SMS, APP }

/** What a format describes, and for transactions, which way money moved and the kind its words give away. */
internal sealed interface Shape {
    class Transaction(val direction: Direction, val kind: (Groups) -> TxnKind) : Shape

    data object CardStatement : Shape

    data object UpcomingMandateDebit : Shape
}

/** The named groups of one match; a name the pattern doesn't define reads as absent. */
internal class Groups(private val match: MatchResult, private val names: Set<String>) {
    operator fun get(name: String): String? = if (name in names) match.groups[name]?.value?.trim() else null

    /** A group outside any optional part of the pattern: a match always captures it. */
    fun required(name: String): String = get(name).orEmpty()
}

/** One known message format: a full-match regex whose named groups are the extraction fields. */
internal class BuiltInTemplate(val formatId: String, val channel: Channel, val shape: Shape, pattern: String) {
    private val regex = Regex(pattern)
    private val names = GROUP_NAME.findAll(pattern).map { it.groupValues[1] }.toSet()

    fun match(text: String): Groups? = regex.matchEntire(text)?.let { Groups(it, names) }

    private companion object {
        val GROUP_NAME = Regex("""\(\?<([A-Za-z][A-Za-z0-9]*)>""")
    }
}

/**
 * The 17 formats parsed without a model (PLAN S2 "top 15 senders"): the 10 financial formats of
 * the catalogue's seen split, the 5 most frequent other transaction formats in the generator v1
 * inboxes (`upi_lite_spend_sms`, `wallet_debit_sms`, `card_upi_spend`, `upi_lite_topup_notif`,
 * `bank_debit_card_pos`), and the IMPS debit and NEFT credit (`bank_imps_debit`,
 * `bank_salary_neft_credit`), so both legs of a transfer between the user's own accounts are read
 * without a statement. Each pattern is the catalogue template (`evals/formats/catalogue.json`)
 * with its placeholders as named groups; everything else must match literally, so a format that
 * drifts falls through to the learned templates, the LLM or review instead of being misread.
 *
 * Group names: `amount`, `balance`, `date`, `account` (last four digits), `merchant`, `ref`;
 * `mode` (UPI, IMPS, ATM, CHRG, INT.PD…) and `refund` feed the kind; `total`, `min`, `due` and
 * `mandate` belong to notices.
 */
internal object BuiltInTemplates {

    private const val NUMBER = """\d[\d,]*(?:\.\d{1,2})?"""
    private const val AMOUNT = """(?<amount>$NUMBER)"""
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

    /** The kind a payment-rail label gives away (`INT.PD`, `UPI-REV`, `ATM`, `CHRG`), else [default]. */
    private fun byMode(direction: Direction, default: TxnKind) = Shape.Transaction(direction) { groups ->
        MODE_KINDS[groups["mode"]?.uppercase()] ?: default
    }

    private val MODE_KINDS = mapOf(
        "INT.PD" to TxnKind.INTEREST,
        "UPI-REV" to TxnKind.REVERSAL,
        "ATM" to TxnKind.ATM_WITHDRAWAL,
        "CHRG" to TxnKind.FEE,
    )

    val ALL: List<BuiltInTemplate> = listOf(
        BuiltInTemplate(
            "bank_upi_debit_a",
            Channel.SMS,
            debit(),
            """Rs\.$AMOUNT debited from $NAME A/c $ACCOUNT on $DATE to VPA $VPA\. UPI Ref No $REF\. """ +
                """Avl Bal Rs\.$BALANCE\. Not you\? Call $PHONE""",
        ),
        BuiltInTemplate(
            "bank_credit_a",
            Channel.SMS,
            byMode(Direction.CREDIT, TxnKind.INCOME),
            """[A-Za-z ]+: A/c $ACCOUNT credited with INR $AMOUNT on $DATE by $MODE(?: from $MERCHANT)?\. """ +
                """Ref $REF\. Avl Bal INR $BALANCE""",
        ),
        BuiltInTemplate(
            "bank_debit_generic_a",
            Channel.SMS,
            byMode(Direction.DEBIT, TxnKind.PURCHASE),
            """Dear Customer, your A/c $ACCOUNT is debited for Rs $AMOUNT on $DATE \d{2}:\d{2} towards """ +
                """$MODE(?:/$MERCHANT)?\. Ref: $REF\. Bal: Rs $BALANCE -$NAME""",
        ),
        BuiltInTemplate(
            "card_spend_a",
            Channel.SMS,
            debit(),
            """INR $AMOUNT spent on $NAME Credit Card $ACCOUNT at $MERCHANT on $DATE:\d{2}:\d{2}:\d{2}\. """ +
                """Avl Lmt: INR $BALANCE\. Not you\? Call $PHONE""",
        ),
        BuiltInTemplate(
            "card_credit_a",
            Channel.SMS,
            Shape.Transaction(Direction.CREDIT) { if (it["refund"] != null) TxnKind.REFUND else TxnKind.INCOME },
            """Rs\.$AMOUNT credited to your $NAME Credit Card $ACCOUNT on $DATE""" +
                """(?<refund> as refund from $MERCHANT)?\. Avl Lmt Rs\.$BALANCE""",
        ),
        BuiltInTemplate(
            "card_statement_a",
            Channel.SMS,
            Shape.CardStatement,
            """$NAME Credit Card $ACCOUNT statement generated\. Total Amt Due: Rs\.(?<total>$NUMBER)\. """ +
                """Min Amt Due: Rs\.(?<min>$NUMBER)\. Payment Due Date: (?<due>$DATE_SHAPES)\. """ +
                """Pay on time to avoid charges\.""",
        ),
        BuiltInTemplate(
            "upi_app_paid_notif_a",
            Channel.APP,
            debit(),
            """Payment successful\n₹$AMOUNT paid to (?<merchant>[^\n]+)\nFrom $NAME · UPI Ref $REF""",
        ),
        BuiltInTemplate(
            "bank_upi_failed_a",
            Channel.SMS,
            debit(TxnKind.FAILED),
            """UPI txn of Rs $AMOUNT from A/c $ACCOUNT to $MERCHANT on $DATE has FAILED\. Ref $REF\. """ +
                """Amount debited, if any, will be reversed within \d+ working days\. -\S+""",
        ),
        BuiltInTemplate(
            "bnpl_spend_notif_a",
            Channel.APP,
            debit(),
            """[^\n:]+: ₹$AMOUNT paid at $MERCHANT on $DATE\. Your bill so far: ₹$NUMBER""",
        ),
        BuiltInTemplate(
            "mandate_predebit_a",
            Channel.SMS,
            Shape.UpcomingMandateDebit,
            """Reminder: Rs\.$AMOUNT will be debited from your $NAME (?:A/c|Card) $ACCOUNT """ +
                """on (?<due>$DATE_SHAPES) towards $MERCHANT under AutoPay mandate (?<mandate>[A-Za-z0-9]+)\. """ +
                """To stop, use your $NAME app\. -\S+""",
        ),
        BuiltInTemplate(
            "upi_lite_spend_sms",
            Channel.SMS,
            debit(),
            """Paid Rs\.$AMOUNT to $MERCHANT using UPI Lite on $DATE\. UPI Lite bal Rs\.$BALANCE\. -\S+""",
        ),
        BuiltInTemplate(
            "wallet_debit_sms",
            Channel.SMS,
            debit(),
            """Rs\.$AMOUNT paid to $MERCHANT from your $NAME Wallet on $DATE\. Txn ID $REF\. """ +
                """Wallet balance Rs\.$BALANCE""",
        ),
        BuiltInTemplate(
            "card_upi_spend",
            Channel.SMS,
            debit(),
            """Rs $AMOUNT debited via UPI from your $NAME RuPay Credit Card $ACCOUNT to $VPA on $DATE\. """ +
                """UPI Ref $REF\. Avl limit Rs $BALANCE""",
        ),
        BuiltInTemplate(
            "upi_lite_topup_notif",
            Channel.APP,
            credit(TxnKind.TOPUP),
            """₹$AMOUNT added to UPI Lite\nUPI Lite balance: ₹$BALANCE""",
        ),
        BuiltInTemplate(
            "bank_debit_card_pos",
            Channel.SMS,
            debit(),
            """Your $NAME Debit Card $ACCOUNT was used for Rs\.$AMOUNT at $MERCHANT on $DATE \d{2}:\d{2}\. """ +
                """Avl Bal Rs\.$BALANCE\. Not you\? Call $PHONE""",
        ),
        BuiltInTemplate(
            "bank_imps_debit",
            Channel.SMS,
            debit(),
            """IMPS: Rs\.$AMOUNT sent from A/c $ACCOUNT to $MERCHANT A/c $COUNTER_ACCOUNT on $DATE \d{2}:\d{2}\. """ +
                """IMPS Ref $REF\. Bal Rs\.$BALANCE""",
        ),
        BuiltInTemplate(
            "bank_salary_neft_credit",
            Channel.SMS,
            credit(),
            """INR $AMOUNT credited to your A/c $ACCOUNT on $DATE via NEFT from $MERCHANT\. UTR $REF\. """ +
                """Avl Bal: INR $BALANCE""",
        ),
    )
}
