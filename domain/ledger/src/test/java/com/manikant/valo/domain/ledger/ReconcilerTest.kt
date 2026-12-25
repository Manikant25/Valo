package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.StatementLine
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.domain.ledger.golden.INDIA
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconcilerTest {

    private val sms =
        Msg("sms", "2026-01-22 19:01:56", 6_210_00, merchant = "tiffintrail.pay@zenora", ref = "602219941533")
    private val notif = notification("notif", "2026-01-22 19:01:29", 6_210_00, "Zenora Bank A/c", "TiffinTrail")
        .copy(ref = "602219941533")

    @Test
    fun `an SMS and a notification for one payment become one transaction with two sources`() {
        val ledger = reconcile(sms, notif)

        val txn = ledger.only()
        assertEquals("i-8744", txn.instrumentId)
        assertEquals("the earliest source dates it", ist("2026-01-22 19:01:29"), txn.occurredAt)
        assertEquals("tiffintrail.pay@zenora", txn.counterparty)
        assertEquals(setOf(SourceType.SMS, SourceType.NOTIFICATION), ledger.sources.map { it.sourceType }.toSet())
        assertEquals(listOf("TiffinTrail", "tiffintrail.pay@zenora"), ledger.printedCounterparties.getValue(txn.id))
    }

    @Test
    fun `a card SMS without a reference merges with the UPI app's notification within the window`() {
        val card = cardSms("card", "2026-02-03 20:11:40", 845_00, "RIDEROO")
        val app = notification("app", "2026-02-03 20:11:02", 845_00, "Kestrel Bank RuPay Credit Card", "RideRoo")
            .copy(ref = "603420123456")
        val ledger = reconcile(card, app)
        assertEquals("i-8148", ledger.only().instrumentId)
        assertEquals("603420123456", ledger.only().refNo)
    }

    @Test
    fun `the same amount twice on one channel is two payments, not a duplicate`() {
        val first = cardSms("c1", "2026-02-03 20:11:40", 120_00, "CHAI")
        val second = cardSms("c2", "2026-02-03 20:13:05", 120_00, "CHAI")
        assertEquals(2, reconcile(first, second).transactions.size)
    }

    @Test
    fun `sources further apart than the window, or with different references, never merge`() {
        val late = notif.copy(id = "late", at = "2026-01-22 19:30:00", ref = null)
        assertEquals(2, reconcile(sms.copy(ref = null), late).transactions.size)
        assertEquals(2, reconcile(sms, notif.copy(ref = "602219999999")).transactions.size)
    }

    @Test
    fun `a failed payment and its successful retry stay apart`() {
        val failed = sms.copy(id = "f", kind = TxnKind.FAILED, ref = "1")
        val retry = notif.copy(id = "r", at = "2026-01-22 19:05:00", ref = null)
        val ledger = reconcile(failed, retry)
        assertEquals(listOf(TxnKind.FAILED, TxnKind.PURCHASE), ledger.transactions.map { it.kind }.sortedBy { it.name })
    }

    @Test
    fun `a message read twice is counted once, and input order never changes the ledger`() {
        val messages = listOf(
            sms,
            notif,
            sms,
            Msg("x", "2026-01-23 10:00:00", 99_00, merchant = "rideroo@kestrel", ref = "602310000001"),
            cardSms("y", "2026-01-23 11:00:00", 450_00, "CAFEMONSOON*BLR"),
        )
        val forward = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(messages.map { it.captured() })
        val backward = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(
            messages.reversed().map {
                it.captured()
            },
        )
        assertEquals(3, forward.transactions.size)
        assertEquals(forward, backward)
    }

    @Test
    fun `a payment made before midnight stays on its day when the SMS arrives after`() {
        val ledger = reconcile(Msg("m", "2026-02-01 00:04:00", 500_00, date = LocalDate(2026, 1, 31)))
        assertEquals(LocalDate(2026, 1, 31), ledger.only().occurredAt.toLocalDateTime(IST).date)
    }

    @Test
    fun `card spend stays on its purchase date, and paying the bill is not spending`() {
        val spend = cardSms("spend", "2026-01-10 13:00:00", 2_000_00, "BAZAARLY*BLR")
        val pay = Msg("pay", "2026-02-05 18:43:00", 2_000_00, merchant = "KESTREL BANK CREDIT", ref = "NB1")
        val credited = cardSms("credited", "2026-02-05 18:44:14", 2_000_00, null, Direction.CREDIT)

        val ledger = reconcile(spend, pay, credited)

        assertEquals(TxnKind.PURCHASE, ledger.byMessage("spend").kind)
        assertEquals(LocalDate(2026, 1, 10), ledger.byMessage("spend").occurredAt.toLocalDateTime(IST).date)
        assertEquals(TxnKind.CARD_BILL_PAYMENT, ledger.byMessage("pay").kind)
        assertEquals(TxnKind.CARD_BILL_PAYMENT, ledger.byMessage("credited").kind)
    }

    @Test
    fun `gaps are shown, never filled - no cash or UPI Lite leg is invented`() {
        val atm = Msg("atm", "2026-01-14 19:06:30", 3_000_00, merchant = "ZENO ATM BLR", ref = "605788")
        val load = Msg("load", "2026-01-15 10:34:18", 1_000_00, merchant = "upilite@paykite", ref = "601510622900")
        val ledger = reconcile(atm, load)
        assertEquals(listOf(TxnKind.ATM_WITHDRAWAL, TxnKind.TOPUP), ledger.transactions.map { it.kind })
        assertTrue(ledger.transactions.all { it.instrumentId == "i-8744" })
        assertTrue(ledger.links.isEmpty())
    }

    @Test
    fun `sources keep message ids and parsed fields, never the message text`() {
        val ledger = reconcile(sms)
        assertEquals(listOf("sms"), ledger.sources.map { it.rawRef })
        assertTrue(ledger.transactions.none { it.note != null })
    }

    @Test
    fun `money is exact to the paisa`() {
        val paise = listOf(1L, 10L, 33_33L, 99_99_99L)
        val messages = paise.mapIndexed { i, p -> Msg("m$i", "2026-01-0${i + 1} 10:00:00", p, ref = "r$i") }
        val ledger = reconcile(*messages.toTypedArray())
        assertEquals(paise.sum(), ledger.transactions.sumOf { it.amount.minor })
    }

    @Test
    fun `statement lines attach to captured transactions or become transactions of their own`() {
        val statement = Statement(
            id = "s1",
            instrumentLast4 = "8744",
            periodStart = LocalDate(2026, 1, 1),
            periodEnd = LocalDate(2026, 1, 31),
            openingBalance = inr(10_000_00),
            closingBalance = inr(10_000_00 - 6_210_00 - 40_00),
            lines = listOf(
                line("l1", LocalDate(2026, 1, 23), 6_210_00, "UPI/602219941533/TIFFINTRAIL", "602219941533"),
                line("l2", LocalDate(2026, 1, 25), 40_00, "SMS CHRG", null),
            ),
        )
        val ledger = Reconciler(
            InstrumentRegistry(regions = INDIA),
        ).reconcile(listOf(sms.captured(), notif.captured()), listOf(statement))

        assertEquals(2, ledger.transactions.size)
        val matched = ledger.byMessage("sms")
        assertEquals(
            setOf("sms", "notif", "l1"),
            ledger.sources.filter {
                it.transactionId == matched.id
            }.map { it.rawRef }.toSet(),
        )
        val lineOnly = ledger.byMessage("l2")
        assertEquals(TxnKind.FEE, lineOnly.kind)
        assertEquals(SourceType.STATEMENT, ledger.sources.single { it.transactionId == lineOnly.id }.sourceType)
        assertTrue(ledger.rejectedStatements.isEmpty())
    }

    @Test
    fun `a statement that does not balance is rejected whole`() {
        val statement = Statement(
            id = "bad",
            instrumentLast4 = "8744",
            periodStart = LocalDate(2026, 1, 1),
            periodEnd = LocalDate(2026, 1, 31),
            openingBalance = inr(10_000_00),
            closingBalance = inr(10_000_00),
            lines = listOf(line("l1", LocalDate(2026, 1, 25), 40_00, "SMS CHRG", null)),
        )
        val ledger = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(emptyList(), listOf(statement))
        assertEquals(listOf("bad"), ledger.rejectedStatements)
        assertTrue(ledger.transactions.isEmpty())
    }

    @Test
    fun `two statements that share lines import each shared line once`() {
        // QA-05 (#243): overlapping exports used to crash the rebuild ("candidate ids must be unique").
        val tea = line("tea", LocalDate(2026, 1, 10), 50_00, "KESTREL CAFE", null)
        val rent = line("rent", LocalDate(2026, 1, 20), 9_000_00, "ZENORA RENT", null)
        val fuel = line("fuel", LocalDate(2026, 2, 3), 1_500_00, "HIGHWAY FUELS", null)
        val january = statement("jan", inr(20_000_00), listOf(tea, rent))
        val overlapping = statement("jan-feb", inr(20_000_00), listOf(tea, rent, fuel))

        val ledger = Reconciler(
            InstrumentRegistry(regions = INDIA),
        ).reconcile(emptyList(), listOf(january, overlapping))

        assertTrue(ledger.rejectedStatements.isEmpty())
        assertEquals(listOf(50_00L, 9_000_00L, 1_500_00L), ledger.transactions.map { it.amount.minor })
        assertEquals(listOf("tea", "rent", "fuel"), ledger.sources.map { it.rawRef })
    }

    @Test
    fun `the CSV and the PDF of the same month import once, whichever comes first`() {
        val lines = listOf(
            line("tea", LocalDate(2026, 1, 10), 50_00, "KESTREL CAFE", null),
            line("rent", LocalDate(2026, 1, 20), 9_000_00, "ZENORA RENT", null),
        )
        val csv = statement("csv", inr(20_000_00), lines)
        val pdf = statement("pdf", inr(20_000_00), lines)

        listOf(listOf(csv, pdf), listOf(pdf, csv), listOf(csv, csv)).forEach { statements ->
            val ledger = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(emptyList(), statements)
            assertEquals(2, ledger.transactions.size)
            assertEquals(2, ledger.sources.size)
        }
    }

    @Test
    fun `a card statement's number registers a card, and its spends stay spends`() {
        // QA-28 (#243): a card's last 4 digits used to register a bank account.
        val spend = line("books", LocalDate(2026, 11, 5), 450_00, "ZENORA BOOKS", null)
        val card = Statement(
            id = "card-nov",
            instrumentLast4 = "1049",
            periodStart = LocalDate(2026, 11, 1),
            periodEnd = LocalDate(2026, 11, 30),
            openingBalance = inr(-3_000_00),
            closingBalance = inr(-3_450_00),
            lines = listOf(spend),
            instrumentType = InstrumentType.CREDIT_CARD,
        )

        val ledger = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(emptyList(), listOf(card))

        assertEquals(InstrumentType.CREDIT_CARD, ledger.instruments.single { it.last4 == "1049" }.type)
        assertEquals(Direction.DEBIT, ledger.only().direction)
        assertEquals(TxnKind.PURCHASE, ledger.only().kind)
    }

    @Test
    fun `a statement put on an account another statement discovered finds it, whatever the ids`() {
        val byNumber =
            statement(
                "z-nov",
                inr(20_000_00),
                listOf(line("tea", LocalDate(2026, 11, 10), 50_00, "KESTREL CAFE", null)),
            )
        val picked = statement(
            "a-dec",
            inr(19_950_00),
            listOf(line("fuel", LocalDate(2026, 12, 3), 1_500_00, "HIGHWAY FUELS", null)),
        )
            .copy(instrumentLast4 = null, instrumentId = "i-8744")

        val ledger = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(emptyList(), listOf(picked, byNumber))

        assertTrue(ledger.rejectedStatements.isEmpty())
        assertEquals(listOf("i-8744", "i-8744"), ledger.transactions.map { it.instrumentId })
    }

    @Test
    fun `an account statement line matches the payment its debit card made`() {
        val account = Msg("acct", "2026-01-02 09:00:00", 100_00, merchant = "ARJUN MEHTA")
        val card = Msg(
            "card",
            "2026-01-03 18:04:00",
            2_262_00,
            last4 = "8440",
            merchant = "HIGHWAYFUELS*BLR",
            body = "Your Zenora Bank Debit Card xx8440 was used",
        )
        val statement = Statement(
            id = "s1",
            instrumentLast4 = "8744",
            periodStart = LocalDate(2026, 1, 1),
            periodEnd = LocalDate(2026, 1, 31),
            openingBalance = inr(10_000_00),
            closingBalance = inr(10_000_00 - 2_262_00),
            lines = listOf(line("l1", LocalDate(2026, 1, 3), 2_262_00, "POS 8440 HIGHWAY FUELS", "6003")),
        )
        val ledger = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(
            listOf(account, card).map {
                it.captured()
            },
            listOf(statement),
        )

        assertEquals(2, ledger.transactions.size)
        assertEquals(ledger.byMessage("card"), ledger.byMessage("l1"))
        assertEquals("i-8440", ledger.byMessage("l1").instrumentId)
        assertEquals(
            listOf("HIGHWAYFUELS*BLR", "HIGHWAY FUELS"),
            ledger.printedCounterparties[ledger.byMessage("l1").id],
        )
    }

    @Test
    fun `a BNPL statement goes to the account the user picked, with what it owes as a negative balance`() {
        val registry = InstrumentRegistry(regions = INDIA)
        val bnpl = registry.provided(InstrumentType.BNPL, "LaterLane")
        val statement = Statement(
            id = "ll-jan",
            instrumentLast4 = null,
            periodStart = LocalDate(2026, 1, 1),
            periodEnd = LocalDate(2026, 1, 31),
            openingBalance = inr(-1_240_00),
            closingBalance = inr(-438_00),
            lines = listOf(
                StatementLine(
                    "r",
                    LocalDate(2026, 1, 6),
                    "REPAYMENT RECEIVED",
                    inr(1_240_00),
                    Direction.CREDIT,
                    "6006",
                    inr(0),
                ),
                StatementLine(
                    "p",
                    LocalDate(2026, 1, 17),
                    "ANNAPURNA KIRANA STORE",
                    inr(438_00),
                    Direction.DEBIT,
                    "LL08",
                    inr(-438_00),
                ),
            ),
            instrumentId = bnpl.id,
        )
        val ledger = Reconciler(registry).reconcile(emptyList(), listOf(statement))

        assertTrue(ledger.rejectedStatements.isEmpty())
        assertEquals(listOf(bnpl.id, bnpl.id), ledger.transactions.map { it.instrumentId })
        assertEquals(TxnKind.CARD_BILL_PAYMENT, ledger.byMessage("r").kind)
        assertEquals(TxnKind.PURCHASE, ledger.byMessage("p").kind)
    }

    @Test
    fun `a bill payment is matched to the card's latest cycle and the cycle shows it paid`() {
        val registry = InstrumentRegistry(regions = INDIA)
        val card = registry.numbered("8148", InstrumentType.CREDIT_CARD, "KSTRBK")
        val january = cycle(card.id, LocalDate(2026, 1, 18), LocalDate(2026, 2, 7), 27_103_14)
        val december = cycle(card.id, LocalDate(2025, 12, 18), LocalDate(2026, 1, 7), 11_000_00)
        val pay = Msg("pay", "2026-02-05 18:43:00", 27_103_14, merchant = "KESTREL BANK CREDIT", ref = "NB1")
        val credited = cardSms("credited", "2026-02-05 18:44:14", 27_103_14, null, Direction.CREDIT)

        val ledger = Reconciler(
            registry,
        ).reconcile(listOf(pay.captured(), credited.captured()), cycles = listOf(december, january))

        val cardSide = ledger.byMessage("credited")
        assertTrue(TxnLink(cardSide.id, january.key, LinkType.BILL_PAYMENT_FOR_CYCLE) in ledger.links)
        assertEquals(inr(27_103_14), ledger.cycles.single { it.statementDate == january.statementDate }.paid)
        assertEquals(inr(0), ledger.cycles.single { it.statementDate == december.statementDate }.paid)
        assertEquals(18, ledger.instruments.single { it.id == card.id }.statementDay)
    }

    @Test
    fun `an account-side bill payment matches the one open cycle whose due amount it equals`() {
        val registry = InstrumentRegistry(regions = INDIA)
        val card = registry.numbered("9664", InstrumentType.CREDIT_CARD, "AMBRBK")
        val open = cycle(card.id, LocalDate(2026, 1, 5), LocalDate(2026, 1, 23), 6_210_00)
        val pay = Msg("pay", "2026-01-22 19:01:56", 6_210_00, merchant = "amber.bill@amber", ref = "602219941533")

        val ledger = Reconciler(registry).reconcile(listOf(pay.captured()), cycles = listOf(open))

        assertEquals(listOf(TxnLink(ledger.only().id, open.key, LinkType.BILL_PAYMENT_FOR_CYCLE)), ledger.links)
        assertEquals(inr(6_210_00), ledger.cycles.single().paid)
    }

    @Test
    fun `an account-side bill payment that fits two cycles is left unmatched`() {
        val registry = InstrumentRegistry(regions = INDIA)
        val first = registry.numbered("9664", InstrumentType.CREDIT_CARD, "AMBRBK")
        val second = registry.numbered("8148", InstrumentType.CREDIT_CARD, "KSTRBK")
        val pay = Msg("pay", "2026-01-22 19:01:56", 5_000_00, merchant = "amber.bill@amber", ref = "1")
        val cycles = listOf(
            cycle(first.id, LocalDate(2026, 1, 5), LocalDate(2026, 1, 23), 5_000_00),
            cycle(second.id, LocalDate(2026, 1, 10), LocalDate(2026, 1, 30), 5_000_00),
        )
        val ledger = Reconciler(registry).reconcile(listOf(pay.captured()), cycles = cycles)
        assertTrue(ledger.links.isEmpty())
    }

    @Test
    fun `a notification that names no instrument merges with the SMS only on a shared reference`() {
        val autopay = Msg(
            "app", "2026-01-20 08:01:43", 119_00, last4 = null, merchant = "TuneBox", ref = "602008678684",
            source = SourceType.NOTIFICATION, sender = "PayKite",
            body = "AutoPay payment successful\n₹119 paid to TuneBox",
        )
        val bank = Msg("bank", "2026-01-20 08:02:34", 119_00, merchant = "TUNEBOX", ref = "602008678684")
        assertEquals("i-8744", reconcile(autopay, bank).only().instrumentId)
        assertEquals(2, reconcile(autopay.copy(ref = null), bank).transactions.size)
    }

    @Test
    fun `a UPI Lite top-up is both legs when the Lite credit is notified too`() {
        val added = Msg(
            "added", "2026-01-01 11:56:37", 500_00, direction = Direction.CREDIT, kind = TxnKind.INCOME, last4 = null,
            source = SourceType.NOTIFICATION, sender = "PayKite",
            body = "₹500 added to UPI Lite\nUPI Lite balance: ₹509",
        )
        val debit = Msg("debit", "2026-01-01 11:57:27", 500_00, merchant = "upilite@paykite", ref = "600111307648")
        val ledger = reconcile(added, debit)
        assertEquals(listOf(TxnKind.TOPUP, TxnKind.TOPUP), ledger.transactions.map { it.kind })
        assertEquals(LinkType.TRANSFER_PAIR, ledger.links.single().linkType)
        assertEquals("i-8744", ledger.instruments.single { it.type == InstrumentType.UPI_LITE }.fundedBy)
    }

    /** A Zenora account statement of debits [lines], from [opening]. */
    private fun statement(id: String, opening: Money, lines: List<StatementLine>) = Statement(
        id = id,
        instrumentLast4 = "8744",
        periodStart = lines.minOf { it.date },
        periodEnd = lines.maxOf { it.date },
        openingBalance = opening,
        closingBalance = opening - Money(lines.sumOf { it.amount.minor }, opening.currency),
        lines = lines,
    )

    private fun line(id: String, date: LocalDate, paise: Long, description: String, ref: String?) =
        StatementLine(id, date, description, inr(paise), Direction.DEBIT, ref, balanceAfter = null)

    private fun cycle(card: String, statement: LocalDate, due: LocalDate, total: Long) =
        CardCycle(card, statement, due, totalDue = inr(total), minDue = inr(total / 20), paid = inr(0))
}

private fun reconcile(
    vararg messages: Msg,
    registry: InstrumentRegistry = InstrumentRegistry(regions = INDIA),
): ReconciledLedger = Reconciler(registry).reconcile(messages.map { it.captured() })

private fun ReconciledLedger.only() = transactions.single()

private fun ReconciledLedger.byMessage(id: String) = transactions.single { txn ->
    sources.any { it.transactionId == txn.id && it.rawRef == id }
}
