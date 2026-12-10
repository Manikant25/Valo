package com.manikant.valo.capture.statements.pdf

import com.manikant.valo.capture.statements.BalanceSemantics
import com.manikant.valo.capture.statements.StatementImportOptions
import com.manikant.valo.capture.statements.StatementImportResult
import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Statement
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Text as PDF renderers extract it. Synthetic statements from fictional institutions only. */
class PdfStatementTextParserTest {

    private fun inr(paise: Long) = Money(paise, Currency.INR)

    private fun imported(result: StatementImportResult): Statement = when (result) {
        is StatementImportResult.Imported -> result.statement
        is StatementImportResult.Rejected -> fail("rejected: ${result.problem}") as Nothing
    }

    private fun problem(result: StatementImportResult): StatementProblem = when (result) {
        is StatementImportResult.Rejected -> result.problem
        is StatementImportResult.Imported -> fail("expected a rejection, got ${result.statement}") as Nothing
    }

    /** Two pages, header repeated, a narration wrapped over two lines, page furniture. */
    private val bankPages = listOf(
        """
        Kestrel Bank
        Statement of account
        Account No: XXXXXXXX8535
        Statement period: 01-01-2026 to 31-01-2026
        Opening Balance: 64,300.00
        Date Narration Chq./Ref.No. Withdrawal Amt. Deposit Amt. Closing Balance
        01-01-2026 NEFT CR-KSTRN260013410570- KSTRN260013410570 92,000.00 1,56,300.00
        SAHYOG TEXTILES PVT LTD
        02-01-2026 ATM WDL KEST ATM JPR 764127 5,000.00 1,51,300.00
        This is a computer generated statement and does not require a signature.
        Page 1 of 2
        """.trimIndent(),
        """
        Kestrel Bank
        Statement of account
        Date Narration Chq./Ref.No. Withdrawal Amt. Deposit Amt. Closing Balance
        06-01-2026 UPI/600610312533/LATERLANE/ 600610312533 1,240.00 1,50,060.00
        laterlane.bill@laterlane
        Closing Balance: 1,50,060.00
        This is a computer generated statement and does not require a signature.
        Page 2 of 2
        """.trimIndent(),
    )

    @Test
    fun `reads a two-page bank statement with wrapped narrations and page furniture`() {
        val statement = imported(PdfStatementTextParser.parse(bankPages, StatementImportOptions("8535")))

        assertEquals(inr(64_300_00), statement.openingBalance)
        assertEquals(inr(1_50_060_00), statement.closingBalance)
        assertEquals(LocalDate(2026, 1, 1), statement.periodStart)
        assertEquals(LocalDate(2026, 1, 31), statement.periodEnd)
        assertEquals(
            listOf(
                "NEFT CR-KSTRN260013410570-SAHYOG TEXTILES PVT LTD",
                "ATM WDL KEST ATM JPR",
                "UPI/600610312533/LATERLANE/laterlane.bill@laterlane",
            ),
            statement.lines.map { it.description },
        )
        assertEquals(listOf("KSTRN260013410570", "764127", "600610312533"), statement.lines.map { it.refNo })
        assertEquals(listOf(Direction.CREDIT, Direction.DEBIT, Direction.DEBIT), statement.lines.map { it.direction })
        assertEquals(inr(1_51_300_00), statement.lines[1].balanceAfter)
        assertTrue(statement.balances)
    }

    @Test
    fun `reads the same table when the renderer keeps drawing order`() {
        // Cell by cell: the date and the narration's first line, its other lines, then the rest.
        val wrappedRows = listOf(
            "01-01-2026 NEFT CR-KSTRN260013410570-" to "KSTRN260013410570 92,000.00 1,56,300.00",
            "06-01-2026 UPI/600610312533/LATERLANE/" to "600610312533 1,240.00 1,50,060.00",
        )
        val drawingOrder = bankPages.map { page ->
            wrappedRows.fold(page) { text, (start, rest) ->
                val lines = text.lines().toMutableList()
                val row = lines.indexOf("$start $rest")
                if (row >= 0) {
                    lines[row] = start
                    lines.add(row + 2, rest)
                }
                lines.joinToString("\n")
            }
        }
        assertTrue(drawingOrder.none { page -> wrappedRows.any { (start, rest) -> "$start $rest" in page } })

        val sortedStatement = imported(PdfStatementTextParser.parse(bankPages))
        val drawnStatement = imported(PdfStatementTextParser.parse(drawingOrder))
        assertEquals(sortedStatement.copy(id = ""), drawnStatement.copy(id = ""))
    }

    @Test
    fun `reads a card statement without a running balance, credits marked Cr`() {
        val card = """
            Amberline Credit Card Statement
            Card No: XXXX XXXX XXXX 7311
            Statement Period: 01 Jan 2026 - 31 Jan 2026
            Previous Balance 31,480.60 Total Amount Due ₹ 2,439.96 Minimum Amount Due 200.00
            Date Transaction Details Ref No Amount (₹)
            05 Jan 2026 QUICKBASKET 654637 2,439.96
            20 Jan 2026 PAYMENT RECEIVED - THANK YOU 700120000001 31,480.60 Cr
        """.trimIndent()
        val options = StatementImportOptions("7311", balanceSemantics = BalanceSemantics.OWED)
        val statement = imported(PdfStatementTextParser.parse(listOf(card), options))

        assertEquals(inr(-31_480_60), statement.openingBalance)
        assertEquals(inr(-2_439_96), statement.closingBalance)
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT), statement.lines.map { it.direction })
        assertEquals("PAYMENT RECEIVED - THANK YOU", statement.lines[1].description)
        assertNull(statement.lines[0].balanceAfter)
        assertEquals(LocalDate(2026, 1, 1), statement.periodStart)
    }

    @Test
    fun `reads a newest-first statement with Dr and Cr amounts and a value date`() {
        val page = """
            Tidewell Bank
            Txn Date Value Date Particulars Ref No Amount Dr/Cr Balance
            2026-01-03 2026-01-03 UPI/600312966485/ANNAPURNA KIRANA STORE 600312966485 765.00 DR 61,035.00
            2026-01-02 2026-01-02 NEFT CR-KSTRN260021797633-DEEPAK JOSHI KSTRN260021797633 25,000.00 CR 61,800.00
            2026-01-01 2026-01-01 UPI/600120861685/IMRAN SHAIKH 600120861685 2,100.00 DR 36,800.00
            Opening Balance 38,900.00 Closing Balance 61,035.00
        """.trimIndent()
        val statement = imported(PdfStatementTextParser.parse(listOf(page)))

        assertEquals(
            listOf(LocalDate(2026, 1, 1), LocalDate(2026, 1, 2), LocalDate(2026, 1, 3)),
            statement.lines.map {
                it.date
            },
        )
        assertEquals(inr(38_900_00), statement.openingBalance)
        assertEquals("UPI/600312966485/ANNAPURNA KIRANA STORE", statement.lines[2].description)
    }

    @Test
    fun `reads dated balance rows, Cr balances, dashes in empty columns and a reference before the narration`() {
        val page = """
            Zenora Bank
            Date Ref No Description Debit Credit Balance
            01/01/2026 BALANCE B/F 10,000.00 Cr
            02/01/2026 600212345678 UPI-CHAI CORNER 450.00 - 9,550.00 Cr
            05/01/2026 KSTRN26005000123 NEFT-SALARY JAN - 1,25,000.00 1,34,550.00 Cr
            31/01/2026 BALANCE C/F 1,34,550.00 Cr
        """.trimIndent()
        val statement = imported(PdfStatementTextParser.parse(listOf(page)))

        assertEquals(inr(10_000_00), statement.openingBalance)
        assertEquals(inr(1_34_550_00), statement.closingBalance)
        assertEquals(listOf("600212345678", "KSTRN26005000123"), statement.lines.map { it.refNo })
        assertEquals(listOf("UPI-CHAI CORNER", "NEFT-SALARY JAN"), statement.lines.map { it.description })
        assertEquals(LocalDate(2026, 1, 31), statement.periodEnd)
    }

    @Test
    fun `a statement-level closing balance wins over page carry-forwards`() {
        val pages = listOf(
            """
            Opening Balance 1,000.00
            Date Narration Debit Credit Balance
            02/01/2026 TEA 100.00 900.00
            Balance C/F 900.00
            """.trimIndent(),
            """
            Balance B/F 900.00
            03/01/2026 COFFEE 200.00 700.00
            Closing Balance 700.00
            """.trimIndent(),
        )
        val statement = imported(PdfStatementTextParser.parse(pages))
        assertEquals(inr(1_000_00), statement.openingBalance)
        assertEquals(inr(700_00), statement.closingBalance)
        assertEquals(2, statement.lines.size)
    }

    @Test
    fun `a misread amount breaks the running balance`() {
        val typo = bankPages.map { it.replace("5,000.00 1,51,300.00", "5,000.00 1,51,200.00") }
        assertEquals(StatementProblem.RunningBalanceBroken(row = 2), problem(PdfStatementTextParser.parse(typo)))
    }

    @Test
    fun `a closing balance that doesn't follow is rejected`() {
        val wrongClosing = bankPages.map { it.replace("Closing Balance: 1,50,060.00", "Closing Balance: 1,50,000.00") }
        assertEquals(
            StatementProblem.RunningBalanceBroken(row = 3),
            problem(PdfStatementTextParser.parse(wrongClosing)),
        )
        val noRunningBalance = """
            Previous Balance 1,000.00 Total Amount Due 1,250.00
            Date Transaction Details Amount
            05/01/2026 BAZAARLY 200.00
        """.trimIndent()
        val options = StatementImportOptions(balanceSemantics = BalanceSemantics.OWED)
        assertEquals(
            StatementProblem.DoesNotBalance(expectedClosing = inr(-1_200_00), closing = inr(-1_250_00)),
            problem(PdfStatementTextParser.parse(listOf(noRunningBalance), options)),
        )
    }

    @Test
    fun `without an opening balance the first row's direction is unknown`() {
        val page = "Date Narration Debit Credit Balance\n02/01/2026 TEA 100.00 900.00\n03/01/2026 COFFEE 200.00 700.00"
        assertEquals(StatementProblem.BalancesUnknown, problem(PdfStatementTextParser.parse(listOf(page))))
        val options = StatementImportOptions(openingBalance = inr(1_000_00))
        assertEquals(inr(700_00), imported(PdfStatementTextParser.parse(listOf(page), options)).closingBalance)
    }

    @Test
    fun `a bank amount without a balance, marker or sign is ambiguous`() {
        val page = "Opening Balance 1,000.00\nDate Narration Amount\n02/01/2026 TEA 100.00"
        assertEquals(StatementProblem.AmbiguousAmount(row = 1), problem(PdfStatementTextParser.parse(listOf(page))))
    }

    @Test
    fun `pages without text are a scan`() {
        assertEquals(StatementProblem.NoText, problem(PdfStatementTextParser.parse(listOf("", " \n "))))
    }

    @Test
    fun `text without a statement table is an unsupported layout`() {
        val letter = "Dear customer,\nYour card is on its way.\nRegards, Kestrel Bank"
        assertEquals(StatementProblem.UnsupportedLayout, problem(PdfStatementTextParser.parse(listOf(letter))))
    }

    @Test
    fun `the same text gives the same ids`() {
        val first = imported(PdfStatementTextParser.parse(bankPages))
        val second = imported(PdfStatementTextParser.parse(bankPages.toList()))
        assertEquals(first, second)
    }
}
