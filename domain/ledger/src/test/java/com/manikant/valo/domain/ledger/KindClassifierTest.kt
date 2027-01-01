package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.domain.ledger.golden.INDIA
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PROJECT §6: only money leaving the whole money map is spending; a refund subtracts from the
 * original purchase; a reversal cancels a failed debit. Each special case is checked with the
 * parser's hint at its least helpful (a plain purchase or income) unless the words carry it.
 */
class KindClassifierTest {

    private val registry = InstrumentRegistry(regions = INDIA).apply {
        numbered("8744", InstrumentType.BANK_ACCOUNT, "ZENBNK")
        numbered("8367", InstrumentType.BANK_ACCOUNT, "KSTRBK")
        numbered("8148", InstrumentType.CREDIT_CARD, "KSTRBK")
    }
    private val classifier = KindClassifier(registry)

    private fun txn(
        id: String,
        at: String,
        paise: Long,
        instrument: String = "i-8744",
        direction: Direction = Direction.DEBIT,
    ) = TxnCandidate(
        id,
        instrument,
        inr(paise),
        direction,
        ist(at),
        refNo = null,
        counterparties = emptyList(),
        kindHint = TxnKind.PURCHASE,
    )

    private fun TxnCandidate.paying(vararg payees: String) = copy(counterparties = payees.toList())

    private fun TxnCandidate.hinted(kind: TxnKind) = copy(kindHint = kind)

    private fun TxnCandidate.ref(ref: String) = copy(refNo = ref)

    private fun TxnCandidate.credit() = copy(direction = Direction.CREDIT, kindHint = TxnKind.INCOME)

    @Test
    fun `an internal transfer is recognised from both legs sharing a reference`() {
        val out = txn("d", "2026-01-02 11:59:42", 35_000_00).paying("ARJUN MEHTA").ref("600211500498")
        val into = txn(
            "c",
            "2026-01-02 12:00:17",
            35_000_00,
            "i-8367",
        ).credit().paying("ARJUN MEHTA").ref("600211500498")

        val result = classifier.classify(listOf(out, into))

        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["d"])
        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["c"])
        assertEquals(listOf(TxnLink("d", "c", LinkType.TRANSFER_PAIR)), result.links)
    }

    @Test
    fun `a transfer teaches the user's name and UPI handle, so a lone leg later is still a transfer`() {
        val out = txn("d1", "2026-01-24 10:16:00", 15_400_00).paying("priya.2218@zenora").ref("602410691022")
        val into = txn(
            "c1",
            "2026-01-24 10:16:30",
            15_400_00,
            "i-8367",
        ).credit().paying("PRIYA NAIR").ref("602410691022")
        classifier.classify(listOf(out, into))

        val later = classifier.classify(
            listOf(
                txn("d2", "2026-02-10 10:15:00", 16_900_00).paying("priya.2218@zenora"),
                txn("d3", "2026-02-11 10:15:00", 5_000_00).paying("Priya Nair"),
                txn("c3", "2026-02-12 10:15:00", 5_000_00).credit().paying("PRIYA NAIR"),
            ),
        )
        assertEquals(TxnKind.INTERNAL_TRANSFER, later.kinds["d2"])
        assertEquals(TxnKind.INTERNAL_TRANSFER, later.kinds["d3"])
        assertEquals(TxnKind.INTERNAL_TRANSFER, later.kinds["c3"])
        val handle = registry.instruments.single { it.type == InstrumentType.UPI_HANDLE }
        assertEquals("priya.2218@zenora", handle.label)
        assertEquals("i-8367", handle.fundedBy)
    }

    @Test
    fun `the same reference on the same instrument is not a transfer`() {
        val purchase = txn("d", "2026-01-02 10:00:00", 500_00).paying("quickbasket@amber").ref("123456789012")
        val refund = txn("c", "2026-01-05 10:00:00", 500_00).credit().paying("QUICKBASKET").ref("123456789012")
        val result = classifier.classify(listOf(purchase, refund))
        assertEquals(TxnKind.PURCHASE, result.kinds["d"])
        assertEquals(TxnKind.REFUND, result.kinds["c"])
        assertEquals(listOf(TxnLink("c", "d", LinkType.REFUND_OF)), result.links)
    }

    @Test
    fun `a card bill payment pairs the account debit with the payee-less card credit`() {
        val out = txn("d", "2026-02-05 18:43:00", 27_103_14).paying("KESTREL BANK CREDIT").ref("NB9793134351")
        val into = txn("c", "2026-02-05 18:44:14", 27_103_14, "i-8148").credit()

        val result = classifier.classify(listOf(out, into))

        assertEquals(TxnKind.CARD_BILL_PAYMENT, result.kinds["d"])
        assertEquals(TxnKind.CARD_BILL_PAYMENT, result.kinds["c"])
        assertEquals(listOf(TxnLink("d", "c", LinkType.TRANSFER_PAIR)), result.links)
    }

    @Test
    fun `a bill payment whose card side never arrived is recognised from the biller ID`() {
        val result = classifier.classify(listOf(txn("d", "2026-01-22 19:01:26", 6_210_00).paying("amber.bill@amber")))
        assertEquals(TxnKind.CARD_BILL_PAYMENT, result.kinds["d"])
    }

    @Test
    fun `a card credit from a merchant is a refund, not a bill payment`() {
        val purchase = txn("d", "2026-01-10 12:00:00", 1_266_00, "i-8148").paying("QUICKBASKET*BLR")
        val bank = txn("b", "2026-01-17 14:20:00", 1_266_00).paying("cafe@kestrel")
        val refund = txn("c", "2026-01-17 14:22:53", 1_266_00, "i-8148").credit().paying("QUICKBASKET")

        val result = classifier.classify(listOf(purchase, bank, refund))

        assertEquals(TxnKind.PURCHASE, result.kinds["b"])
        assertEquals(TxnKind.REFUND, result.kinds["c"])
        assertEquals(listOf(TxnLink("c", "d", LinkType.REFUND_OF)), result.links)
    }

    @Test
    fun `a payee-less card credit does not pair with an unrelated purchase hours away`() {
        val purchase = txn("d", "2026-01-17 09:00:00", 2_000_00).paying("cafe@kestrel")
        val credit = txn("c", "2026-01-17 14:00:00", 2_000_00, "i-8148").credit()
        val result = classifier.classify(listOf(purchase, credit))
        assertEquals(TxnKind.PURCHASE, result.kinds["d"])
        assertEquals(TxnKind.CARD_BILL_PAYMENT, result.kinds["c"])
        assertTrue(result.links.isEmpty())
    }

    @Test
    fun `loading UPI Lite or a wallet is a top-up and records which account funds it`() {
        val result = classifier.classify(
            listOf(
                txn("lite", "2026-01-09 10:35:53", 1_000_00).paying("UPI Lite", "upilite@paykite"),
                txn("wallet", "2026-01-10 10:35:53", 500_00).paying("addmoney@pocketly"),
            ),
        )
        assertEquals(TxnKind.TOPUP, result.kinds["lite"])
        assertEquals(TxnKind.TOPUP, result.kinds["wallet"])
        assertEquals("i-8744", registry.provided(InstrumentType.UPI_LITE, "paykite").fundedBy)
        assertEquals("i-8744", registry.provided(InstrumentType.WALLET, "pocketly").fundedBy)
    }

    @Test
    fun `an ATM withdrawal moves money to cash`() {
        val result = classifier.classify(listOf(txn("atm", "2026-01-14 19:06:10", 3_000_00).paying("ZENO ATM BLR")))
        assertEquals(TxnKind.ATM_WITHDRAWAL, result.kinds["atm"])
        assertTrue(registry.instruments.any { it.type == InstrumentType.CASH })
    }

    @Test
    fun `a reversal cancels the failed debit with the same reference`() {
        val failed = txn(
            "f",
            "2026-01-23 19:51:27",
            1_532_23,
        ).hinted(TxnKind.FAILED).paying("CAREPLUS PHARMACY").ref("602319291389")
        val retry = txn("p", "2026-01-23 19:58:00", 1_532_23).paying("careplus@tidewell").ref("602319555555")
        val reversal = txn(
            "r",
            "2026-01-26 09:31:36",
            1_532_23,
        ).credit().paying("CAREPLUS PHARMACY").ref("602319291389")

        val result = classifier.classify(listOf(failed, retry, reversal))

        assertEquals(TxnKind.FAILED, result.kinds["f"])
        assertEquals(TxnKind.PURCHASE, result.kinds["p"])
        assertEquals(
            "the shared reference makes it a reversal whatever the parser said",
            TxnKind.REVERSAL,
            result.kinds["r"],
        )
        assertEquals(listOf(TxnLink("r", "f", LinkType.REVERSAL_OF)), result.links)
    }

    @Test
    fun `a reversal without the reference cancels the latest failed debit to the same payee`() {
        val failed = txn("f", "2026-01-23 19:51:27", 451_00).hinted(TxnKind.FAILED).paying("RIDEROO")
        val reversal = txn("r", "2026-01-25 09:00:00", 451_00).credit().hinted(TxnKind.REVERSAL).paying("RIDEROO")
        val result = classifier.classify(listOf(failed, reversal))
        assertEquals(listOf(TxnLink("r", "f", LinkType.REVERSAL_OF)), result.links)
    }

    @Test
    fun `a refund links to the purchase of the same amount, then to the latest open purchase`() {
        val older = txn("p1", "2026-01-04 10:00:00", 1_590_00).paying("quickbasket@amber")
        val exact = txn("p2", "2026-01-09 10:00:00", 1_143_69).paying("QuickBasket")
        val other = txn("p3", "2026-01-10 10:00:00", 1_143_69).paying("bazaarly@amber")
        val full = txn("r1", "2026-01-18 19:46:00", 1_143_69).credit().hinted(TxnKind.REFUND).paying("QUICKBASKET")
        val partial = txn("r2", "2026-01-19 10:00:00", 700_00).credit().hinted(TxnKind.REFUND).paying("QUICKBASKET")

        val result = classifier.classify(listOf(older, exact, other, full, partial))

        assertEquals(
            setOf(TxnLink("r1", "p2", LinkType.REFUND_OF), TxnLink("r2", "p1", LinkType.REFUND_OF)),
            result.links.toSet(),
        )
    }

    @Test
    fun `refunds never add up to more than the purchase`() {
        val purchase = txn("p", "2026-01-04 10:00:00", 1_000_00).paying("TRENDORA*JPR")
        val first = txn("r1", "2026-01-08 10:00:00", 600_00).credit().hinted(TxnKind.REFUND).paying("TRENDORA")
        val second = txn("r2", "2026-01-09 10:00:00", 600_00).credit().hinted(TxnKind.REFUND).paying("TRENDORA")
        val result = classifier.classify(listOf(purchase, first, second))
        assertEquals(listOf(TxnLink("r1", "p", LinkType.REFUND_OF)), result.links)
        assertEquals(TxnKind.REFUND, result.kinds["r2"])
    }

    @Test
    fun `a full refund keeps its purchase even when an earlier partial refund could have taken it`() {
        val first = txn("p1", "2026-06-01 10:00:00", 3_000_00).paying("bazaarly@amber")
        val second = txn("p2", "2026-06-10 10:00:00", 5_064_00).paying("bazaarly@amber")
        val partial = txn("r1", "2026-06-12 10:00:00", 1_000_00).credit().hinted(TxnKind.REFUND).paying("BAZAARLY")
        val full = txn("r2", "2026-06-19 10:00:00", 5_064_00).credit().hinted(TxnKind.REFUND).paying("BAZAARLY")

        val result = classifier.classify(listOf(first, second, partial, full))

        assertEquals(
            setOf(TxnLink("r1", "p1", LinkType.REFUND_OF), TxnLink("r2", "p2", LinkType.REFUND_OF)),
            result.links.toSet(),
        )
    }

    @Test
    fun `a UPI Lite purchase refunded to the funding account is linked`() {
        val lite = registry.provided(InstrumentType.UPI_LITE, "paykite")
        registry.inferFundedBy(lite.id, "i-8744")
        val purchase = txn("p", "2026-01-04 10:00:00", 150_00, lite.id).paying("Campus Canteen")
        val refund = txn(
            "r",
            "2026-01-06 10:00:00",
            150_00,
        ).credit().hinted(TxnKind.REFUND).paying("campuscanteen@paykite")
        assertEquals(listOf(TxnLink("r", "p", LinkType.REFUND_OF)), classifier.classify(listOf(purchase, refund)).links)
    }

    @Test
    fun `fees, interest and EMIs keep the parser's kind or are read from the payee`() {
        val result = classifier.classify(
            listOf(
                txn("fee", "2026-03-31 22:35:00", 17_70).paying("SMS ALERT CHARGES"),
                txn("int", "2026-03-18 00:30:00", 412_00, "i-8148").paying("Finance Charges"),
                txn("emi", "2026-01-05 08:54:00", 21_350_00).paying("GREENLEAF HOME FINAN").hinted(TxnKind.EMI),
                txn("intc", "2026-03-31 22:05:00", 1_059_23).credit().hinted(TxnKind.INTEREST),
            ),
        )
        assertEquals(TxnKind.FEE, result.kinds["fee"])
        assertEquals(TxnKind.INTEREST, result.kinds["int"])
        assertEquals(TxnKind.EMI, result.kinds["emi"])
        assertEquals(TxnKind.INTEREST, result.kinds["intc"])
    }

    @Test
    fun `ordinary spending and income stay as they are`() {
        val result = classifier.classify(
            listOf(
                txn("p", "2026-01-01 13:13:54", 296_00).paying("tiffintrail.pay@zenora"),
                txn("i", "2026-01-31 11:07:03", 118_500_00).credit().paying("ACME INFOTECH PVT LTD"),
            ),
        )
        assertEquals(mapOf("p" to TxnKind.PURCHASE, "i" to TxnKind.INCOME), result.kinds)
        assertTrue(result.links.isEmpty())
    }

    @Test
    fun `a UPI refund to an account reads like income but is a refund of the purchase it undoes`() {
        val purchase = txn("p", "2026-01-06 10:00:00", 946_00).paying("quickbasket@amber")
        val refund = txn("r", "2026-01-12 18:04:00", 946_00).credit().paying("QUICKBASKET")

        val result = classifier.classify(listOf(purchase, refund))

        assertEquals(TxnKind.REFUND, result.kinds["r"])
        assertEquals(listOf(TxnLink("r", "p", LinkType.REFUND_OF)), result.links)
    }

    @Test
    fun `a partial UPI refund with several purchases takes an equal amount first, then the latest that covers it`() {
        val big = txn("p1", "2026-03-01 10:00:00", 6_447_00).paying("bazaarly@amber")
        val equal = txn("p2", "2026-03-05 10:00:00", 1_200_00).paying("bazaarly@amber")
        val small = txn("p3", "2026-03-08 10:00:00", 300_00).paying("bazaarly@amber")
        val full = txn("r1", "2026-03-10 10:00:00", 1_200_00).credit().paying("bazaarly@amber")
        val partial = txn("r2", "2026-03-11 10:00:00", 2_449_86).credit().paying("bazaarly@amber")

        val result = classifier.classify(listOf(big, equal, small, full, partial))

        assertEquals(TxnKind.REFUND, result.kinds["r1"])
        assertEquals(TxnKind.REFUND, result.kinds["r2"])
        assertEquals(
            setOf(TxnLink("r1", "p2", LinkType.REFUND_OF), TxnLink("r2", "p1", LinkType.REFUND_OF)),
            result.links.toSet(),
        )
    }

    @Test
    fun `money back beyond what is left of the purchase stays income`() {
        val purchase = txn("p", "2026-01-04 10:00:00", 1_000_00).paying("trendora@kestrel")
        val first = txn("r1", "2026-01-08 10:00:00", 600_00).credit().paying("trendora@kestrel")
        val second = txn("r2", "2026-01-09 10:00:00", 600_00).credit().paying("trendora@kestrel")
        val afterwards = txn("p2", "2026-01-20 10:00:00", 1_000_00).paying("trendora@kestrel")

        val result = classifier.classify(listOf(purchase, first, second, afterwards))

        assertEquals(TxnKind.REFUND, result.kinds["r1"])
        assertEquals(TxnKind.INCOME, result.kinds["r2"])
        assertEquals(listOf(TxnLink("r1", "p", LinkType.REFUND_OF)), result.links)
    }

    @Test
    fun `a payer who sent more than the user ever paid them is a source of income`() {
        val purchase = txn("p", "2026-01-04 10:00:00", 1_000_00).paying("trendora@kestrel")
        val first = txn("c1", "2026-01-08 10:00:00", 600_00).credit().paying("trendora@kestrel")
        val second = txn("c2", "2026-01-09 10:00:00", 600_00).credit().paying("trendora@kestrel")

        val result = classifier.classify(listOf(purchase, first, second))

        assertEquals(TxnKind.INCOME, result.kinds["c1"])
        assertEquals(TxnKind.INCOME, result.kinds["c2"])
        assertTrue(result.links.isEmpty())
    }

    @Test
    fun `a purchase the words already show refunded is not refunded again`() {
        val purchase = txn("p", "2026-01-04 10:00:00", 1_000_00).paying("trendora@kestrel")
        val said = txn("r1", "2026-01-08 10:00:00", 1_000_00).credit().hinted(TxnKind.REFUND).paying("TRENDORA")
        val later = txn("c", "2026-01-09 10:00:00", 1_000_00).credit().paying("trendora@kestrel")

        val result = classifier.classify(listOf(purchase, said, later))

        assertEquals(TxnKind.INCOME, result.kinds["c"])
        assertEquals(listOf(TxnLink("r1", "p", LinkType.REFUND_OF)), result.links)
    }

    @Test
    fun `a credit from a merchant is income without a recent purchase it could undo`() {
        val old = txn("p1", "2026-01-01 10:00:00", 2_000_00).paying("trendora@kestrel")
        val elsewhere = txn("p2", "2026-03-01 10:00:00", 2_000_00).paying("bazaarly@amber")
        val otherAccount = txn("p3", "2026-03-02 10:00:00", 2_000_00, "i-8367").paying("trendora@kestrel")
        val credit = txn("c", "2026-03-10 10:00:00", 1_500_00).credit().paying("trendora@kestrel")

        val result = classifier.classify(listOf(old, elsewhere, otherAccount, credit))

        assertEquals(TxnKind.INCOME, result.kinds["c"])
        assertTrue(result.links.isEmpty())
    }

    @Test
    fun `a credit larger than the purchase is income`() {
        val purchase = txn("p", "2026-01-04 10:00:00", 500_00).paying("quickbasket@amber")
        val credit = txn("c", "2026-01-08 10:00:00", 500_01).credit().paying("quickbasket@amber")
        assertEquals(TxnKind.INCOME, classifier.classify(listOf(purchase, credit)).kinds["c"])
    }

    @Test
    fun `a friend paying back, a salary and a client who also gets paid stay income`() {
        val dinner = txn("p1", "2026-02-01 21:00:00", 1_200_00).paying("rahul.verma@paykite")
        val friend = txn("c1", "2026-02-02 09:00:00", 600_00).credit().paying("RAHUL VERMA")
        val canteen = txn("p2", "2026-02-03 13:00:00", 90_000_00).paying("ACME INFOTECH")
        val salary = txn("c2", "2026-02-28 11:00:00", 85_000_00).credit().paying("ACME INFOTECH SALARY")
        val software = txn("p3", "2026-02-05 10:00:00", 30_000_00).paying("brightwave@kestrel")
        val invoices = (1..3).map { month ->
            txn("c3-$month", "2026-02-1$month 10:00:00", 25_000_00).credit().paying("brightwave@kestrel")
        }

        val result = classifier.classify(listOf(dinner, friend, canteen, salary, software) + invoices)

        assertEquals(TxnKind.INCOME, result.kinds["c1"])
        assertEquals(TxnKind.INCOME, result.kinds["c2"])
        invoices.forEach { assertEquals(it.id, TxnKind.INCOME, result.kinds[it.id]) }
        assertTrue(result.links.isEmpty())
    }

    @Test
    fun `a transfer's credit read before its debit is paired when the debit arrives`() {
        val into = txn("c", "2026-01-02 10:04:46", 35_000_00, "i-8367").credit().paying("ARJUN MEHTA").ref("6002107")
        val alone = classifier.classify(listOf(into))
        assertEquals(TxnKind.INCOME, alone.kinds["c"])

        val out = txn("d", "2026-01-02 22:05:43", 35_000_00).paying("ARJUN MEHTA").ref("6002107")
        val later = txn("c2", "2026-02-02 11:29:59", 35_000_00, "i-8367").credit().paying("ARJUN MEHTA")
        val result = KindClassifier(registry).classify(listOf(into, later, out))

        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["c"])
        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["d"])
        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["c2"])
        assertEquals(listOf(TxnLink("d", "c", LinkType.TRANSFER_PAIR)), result.links)
    }

    @Test
    fun `a card bill paid through a bill-pay app pairs with the card's payment alert days later`() {
        val viaApp = txn("d", "2026-03-10 09:00:00", 12_480_50).paying("CRED Club")
        val received = txn("c", "2026-03-11 18:30:00", 12_480_50, "i-8148").credit()
            .hinted(TxnKind.CARD_BILL_PAYMENT)

        val result = KindClassifier(registry).classify(listOf(viaApp, received))

        assertEquals(TxnKind.CARD_BILL_PAYMENT, result.kinds["d"])
        assertEquals(TxnKind.CARD_BILL_PAYMENT, result.kinds["c"])
        assertEquals(listOf(TxnLink("d", "c", LinkType.TRANSFER_PAIR)), result.links)

        val nextMonth = txn("d2", "2026-04-10 09:00:00", 9_000_00).paying("CRED Club")
        assertEquals(TxnKind.CARD_BILL_PAYMENT, classifier.classify(listOf(viaApp, received, nextMonth)).kinds["d2"])
    }

    @Test
    fun `paying a bill-pay app with no card credit to match stays a purchase`() {
        val viaApp = txn("d", "2026-03-10 09:00:00", 12_480_50).paying("CRED Club")
        val otherAmount = txn("c", "2026-03-11 18:30:00", 12_000_00, "i-8148").credit()
            .hinted(TxnKind.CARD_BILL_PAYMENT)

        val result = KindClassifier(
            InstrumentRegistry(regions = INDIA).apply {
                numbered("8744", InstrumentType.BANK_ACCOUNT, "ZENBNK")
                numbered("8148", InstrumentType.CREDIT_CARD, "KSTRBK")
            },
        ).classify(listOf(viaApp, otherAmount))

        assertEquals(TxnKind.PURCHASE, result.kinds["d"])
        assertEquals(TxnKind.CARD_BILL_PAYMENT, result.kinds["c"])
        assertTrue(result.links.isEmpty())
    }

    @Test
    fun `paying a bill-pay app exactly what one open bill asks is a bill payment, without the card's alert`() {
        // The card's bank sent no payment alert (or it wasn't read): only the bill and the account debit are known.
        val bill =
            CardCycle("i-8148", LocalDate(2026, 3, 1), LocalDate(2026, 3, 21), inr(12_480_50), inr(624_00), inr(0))
        val total = txn("d1", "2026-03-10 09:00:00", 12_480_50).paying("CRED Club")
        val minimum = txn("d2", "2026-03-24 09:00:00", 624_00).paying("cred.club@kestrel")
        val otherAmount = txn("d3", "2026-03-12 09:00:00", 5_000_00).paying("CRED Club")
        val beforeTheBill = txn("d4", "2026-02-27 09:00:00", 12_480_50).paying("CRED Club")
        val notTheApp = txn("d5", "2026-03-11 09:00:00", 12_480_50).paying("ARJUN MEHTA")

        val result = KindClassifier(registry).classify(
            listOf(total, minimum, otherAmount, beforeTheBill, notTheApp),
            cycles = listOf(bill),
        )

        assertEquals(TxnKind.CARD_BILL_PAYMENT, result.kinds["d1"])
        assertEquals("minimum due, within the grace days", TxnKind.CARD_BILL_PAYMENT, result.kinds["d2"])
        assertEquals("the app takes other payments too", TxnKind.PURCHASE, result.kinds["d3"])
        assertEquals("no bill was open yet", TxnKind.PURCHASE, result.kinds["d4"])
        assertEquals("a person paid the same amount is not a bill", TxnKind.PURCHASE, result.kinds["d5"])
    }

    @Test
    fun `a bill-pay app payment that two open bills could be is left a purchase`() {
        val first = CardCycle("i-8148", LocalDate(2026, 3, 1), LocalDate(2026, 3, 21), inr(9_000_00), null, inr(0))
        val second = CardCycle("i-9001", LocalDate(2026, 3, 3), LocalDate(2026, 3, 23), inr(9_000_00), null, inr(0))
        val payment = txn("d", "2026-03-10 09:00:00", 9_000_00).paying("CRED Club")

        val result = KindClassifier(registry).classify(listOf(payment), cycles = listOf(first, second))

        assertEquals(TxnKind.PURCHASE, result.kinds["d"])
    }

    @Test
    fun `money sent to another person is spending, and to the user's own account is not`() {
        // A person (a friend, a landlord, a shop on a personal handle) is outside the money map.
        val toPerson = txn("p", "2026-03-10 09:00:00", 1_500_00).paying("neha.k@zenora")
        // The user's own account elsewhere, recognised by both legs or by a name a transfer taught.
        val out = txn("d", "2026-03-11 10:00:00", 20_000_00).paying("PRIYA NAIR").ref("607011223344")
        val into = txn("c", "2026-03-11 10:00:30", 20_000_00, "i-8367").credit().paying("PRIYA NAIR")
            .ref("607011223344")
        val laterAlone = txn("d2", "2026-03-20 10:00:00", 5_000_00).paying("Priya Nair")

        val result = classifier.classify(listOf(toPerson, out, into, laterAlone))

        assertEquals(TxnKind.PURCHASE, result.kinds["p"])
        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["d"])
        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["c"])
        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["d2"])
    }

    @Test
    fun `a transfer to the profile's name at a bank Valo doesn't read is not spending, in any printing (#294)`() {
        val registry = InstrumentRegistry(ownerNames = listOf("Arjun Mehta"), regions = INDIA).apply {
            numbered("8744", InstrumentType.BANK_ACCOUNT, "ZENBNK")
        }
        val out = txn("d1", "2026-03-01 10:00:00", 40_000_00).paying("MR MEHTA ARJUN")
        val initials = txn("d2", "2026-03-05 10:00:00", 10_000_00).paying("A MEHTA", "arjun.m@kestrel")
        val byHandle = txn("d3", "2026-03-09 10:00:00", 5_000_00).paying("arjun.m@kestrel")
        val family = txn("p", "2026-03-10 10:00:00", 2_000_00).paying("PRIYA MEHTA")

        val result = KindClassifier(registry).classify(listOf(out, initials, byHandle, family))

        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["d1"])
        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["d2"])
        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["d3"])
        assertEquals(TxnKind.PURCHASE, result.kinds["p"])
    }

    @Test
    fun `a first-name profile takes a full name as the user only when it also sent them money (#294)`() {
        val registry = InstrumentRegistry(ownerNames = listOf("Arjun"), regions = INDIA).apply {
            numbered("8744", InstrumentType.BANK_ACCOUNT, "ZENBNK")
        }
        val out = txn("d", "2026-04-01 10:00:00", 30_000_00).paying("ARJUN K MEHTA")
        val back = txn("c", "2026-04-20 10:00:00", 12_000_00).credit().paying("MEHTA ARJUN K")
        val namesake = txn("p", "2026-04-02 10:00:00", 800_00).paying("ARJUN SINGH")

        val result = KindClassifier(registry).classify(listOf(out, back, namesake))

        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["d"])
        assertEquals(TxnKind.INTERNAL_TRANSFER, result.kinds["c"])
        assertEquals(TxnKind.PURCHASE, result.kinds["p"])
    }

    @Test
    fun `without money coming back, a first-name match stays spending (#294)`() {
        val registry = InstrumentRegistry(ownerNames = listOf("Arjun"), regions = INDIA).apply {
            numbered("8744", InstrumentType.BANK_ACCOUNT, "ZENBNK")
        }
        val out = txn("d", "2026-04-01 10:00:00", 30_000_00).paying("ARJUN K MEHTA")

        assertEquals(TxnKind.PURCHASE, KindClassifier(registry).classify(listOf(out)).kinds["d"])
    }

    @Test
    fun `money into investments is neither spending nor income, and a dividend stays earned (#294)`() {
        val fund = txn("f", "2026-05-05 09:00:00", 5_000_00).paying("LUMEN MUTUAL FUND")
        val sip = txn("s", "2026-05-05 09:01:00", 2_500_00).paying("lumenfund.iccl2@kestrel")
        // Banks cut the clearing corporation's name short in an ACH debit.
        val cutShort = txn("a", "2026-05-05 09:02:00", 1_500_00).paying("ACHDR/Indian Cle")
        val pension = txn("n", "2026-05-06 09:00:00", 1_000_00).paying("NPS TRUST")
        val deposit = txn("d", "2026-05-07 09:00:00", 20_000_00).paying("Fixed Deposit booked")
        val cafe = txn("c", "2026-05-08 09:00:00", 350_00).paying("SIP AND SAVOR CAFE")
        val redeemed = txn("r", "2026-05-20 09:00:00", 8_000_00).credit().paying("LUMEN MUTUAL FUND")
        val dividend = txn("v", "2026-05-21 09:00:00", 120_00).credit().paying("LUMEN MF DIVIDEND")

        val result = classifier.classify(listOf(fund, sip, cutShort, pension, deposit, cafe, redeemed, dividend))

        listOf("f", "s", "a", "n", "d", "r").forEach { assertEquals(it, TxnKind.INVESTMENT, result.kinds[it]) }
        assertEquals(TxnKind.PURCHASE, result.kinds["c"])
        assertEquals(TxnKind.INCOME, result.kinds["v"])
    }

    @Test
    fun `cashback credited to a card is earned, not a bill payment or a refund`() {
        val cashback = txn("c", "2026-03-11 18:30:00", 150_00, "i-8148").credit().paying("Cashback")
        val sameAmount = txn("d", "2026-03-11 18:35:00", 150_00)

        val result = classifier.classify(listOf(sameAmount, cashback))

        assertEquals(TxnKind.INCOME, result.kinds["c"])
        assertEquals(TxnKind.PURCHASE, result.kinds["d"])
        assertTrue(result.links.isEmpty())
    }

    @Test
    fun `a card's own debit is never its bill payment, whoever read it (QA-07)`() {
        val spend = txn("s", "2026-03-12 13:05:00", 375_00, "i-8148").paying("Corner Cafe")
            .hinted(TxnKind.CARD_BILL_PAYMENT)
        val noPayee = txn("n", "2026-03-12 13:07:00", 375_00, "i-8148").hinted(TxnKind.CARD_BILL_PAYMENT)

        val result = classifier.classify(listOf(spend, noPayee))

        assertEquals(TxnKind.PURCHASE, result.kinds["s"])
        assertEquals(TxnKind.PURCHASE, result.kinds["n"])
    }

    @Test
    fun `the model's bill payment with a shop as payee is a purchase there (QA-07)`() {
        // A card the text doesn't type ("Kestrel card XX4417") is a guessed account: the payee decides.
        val spend = txn("s", "2026-03-12 13:05:00", 375_00).paying("Corner Cafe")
            .hinted(TxnKind.CARD_BILL_PAYMENT).copy(hintByModel = true)

        assertEquals(TxnKind.PURCHASE, classifier.classify(listOf(spend)).kinds["s"])
    }

    @Test
    fun `a bill payment hint stays when the payee is a card bill, or none is printed, or a template read it`() {
        val toCardBill = txn("b", "2026-03-14 09:00:00", 4_200_00).paying("KESTREL CREDIT CARD")
            .hinted(TxnKind.CARD_BILL_PAYMENT).copy(hintByModel = true)
        val noPayee = txn("n", "2026-03-15 09:00:00", 3_100_00).hinted(TxnKind.CARD_BILL_PAYMENT)
            .copy(hintByModel = true)
        val template = txn("t", "2026-03-16 09:00:00", 2_900_00).paying("KSTRBK CARDS")
            .hinted(TxnKind.CARD_BILL_PAYMENT)

        val toCardNumber = txn("c", "2026-03-17 09:00:00", 1_750_00).paying("Card ending 6603")
            .hinted(TxnKind.CARD_BILL_PAYMENT).copy(hintByModel = true)

        val result = classifier.classify(listOf(toCardBill, noPayee, template, toCardNumber))

        assertEquals(TxnKind.CARD_BILL_PAYMENT, result.kinds["b"])
        assertEquals(TxnKind.CARD_BILL_PAYMENT, result.kinds["n"])
        assertEquals(TxnKind.CARD_BILL_PAYMENT, result.kinds["t"])
        assertEquals(TxnKind.CARD_BILL_PAYMENT, result.kinds["c"])
    }
}
