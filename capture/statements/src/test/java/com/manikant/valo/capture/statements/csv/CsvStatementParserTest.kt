package com.manikant.valo.capture.statements.csv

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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Synthetic statements from fictional institutions only (see evals/generator/world.py). */
class CsvStatementParserTest {

    private fun inr(paise: Long) = Money(paise, Currency.INR)

    private val bankFormat = CsvStatementFormat(
        date = "Txn Date",
        description = "Narration",
        amounts = AmountColumns.DebitCredit(debit = "Withdrawal Amt.", credit = "Deposit Amt."),
        reference = "Chq./Ref.No.",
        balance = "Closing Balance",
    )

    /** Preamble, header, three lines oldest first, then a totals footer. */
    private val bankCsv = """
        Kestrel Bank,Statement of account
        Account No,XXXXXXXX8535
        Period,01/01/2026 to 31/01/2026

        Txn Date,Narration,Chq./Ref.No.,Value Dt,Withdrawal Amt.,Deposit Amt.,Closing Balance
        02/01/26,UPI-CHAI CORNER-chai.corner@kestrel,600212345678,02/01/26,450.00,,"1,04,550.00"
        05/01/26,NEFT-SALARY JAN-TIDEWELL LABS,KSTRN26005000123,05/01/26,,"1,25,000.00","2,29,550.00"
        10/01/26,"RENT JAN, FLAT 4B",,10/01/26,"25,000",,"2,04,550.00"
        Statement Summary,,,,"25,450.00","1,25,000.00",
        Generated on,31/01/2026 23:59,,,,,
    """.trimIndent()

    private fun imported(result: StatementImportResult): Statement = when (result) {
        is StatementImportResult.Imported -> result.statement
        is StatementImportResult.Rejected -> fail("rejected: ${result.problem}") as Nothing
    }

    private fun problem(result: StatementImportResult): StatementProblem = when (result) {
        is StatementImportResult.Rejected -> result.problem
        is StatementImportResult.Imported -> fail("expected a rejection, got ${result.statement}") as Nothing
    }

    @Test
    fun `reads a debit and credit statement with Indian amounts`() {
        val statement = imported(CsvStatementParser.parse(bankCsv, bankFormat, StatementImportOptions("8535")))

        assertEquals(inr(1_05_000_00), statement.openingBalance)
        assertEquals(inr(2_04_550_00), statement.closingBalance)
        assertEquals(LocalDate(2026, 1, 2), statement.periodStart)
        assertEquals(LocalDate(2026, 1, 10), statement.periodEnd)
        assertEquals("8535", statement.instrumentLast4)
        assertTrue(statement.balances)

        val (tea, salary, rent) = statement.lines
        assertEquals(inr(450_00), tea.amount)
        assertEquals(Direction.DEBIT, tea.direction)
        assertEquals("600212345678", tea.refNo)
        assertEquals(inr(1_04_550_00), tea.balanceAfter)
        assertEquals(inr(1_25_000_00), salary.amount)
        assertEquals(Direction.CREDIT, salary.direction)
        assertEquals("RENT JAN, FLAT 4B", rent.description)
        assertEquals(null, rent.refNo)
        assertEquals(3, statement.lines.size)
    }

    @Test
    fun `detects the bank layout from its header`() {
        assertEquals(bankFormat, CsvStatementParser.detect(bankCsv))
        assertEquals(
            imported(CsvStatementParser.parse(bankCsv, bankFormat)),
            imported(CsvStatementParser.parse(bankCsv)),
        )
    }

    @Test
    fun `puts a newest-first file in date order using the running balance`() {
        val newestFirst = """
            Date,Description,Debit,Credit,Balance
            10/01/2026,RENT JAN,"25,000.00",,"2,04,550.00"
            10/01/2026,NEFT-SALARY JAN,,"1,25,000.00","2,29,550.00"
            02/01/2026,UPI-CHAI CORNER,450.00,,"1,04,550.00"
        """.trimIndent()
        val statement = imported(CsvStatementParser.parse(newestFirst))

        assertEquals(listOf("UPI-CHAI CORNER", "NEFT-SALARY JAN", "RENT JAN"), statement.lines.map { it.description })
        assertEquals(inr(1_05_000_00), statement.openingBalance)
        assertEquals(inr(2_04_550_00), statement.closingBalance)
    }

    @Test
    fun `a running balance that breaks in both orders is rejected`() {
        val typo = bankCsv.replace("\"25,000\"", "\"25,001\"")
        assertEquals(
            StatementProblem.RunningBalanceBroken(row = 8),
            problem(CsvStatementParser.parse(typo, bankFormat)),
        )
    }

    private val signedCsv = """
        Date,Particulars,Amount
        05-Jan-2026,UPI/PAYKITE/ASHA PROVISIONS,"-1,234.50"
        06-Jan-2026,REFUND/AMBERLINE MART,320.00 Cr
        07-Jan-2026,ATM WDL ZENORA,"2,000.00 Dr"
        08-Jan-2026,CHARGES,(118.00)
    """.trimIndent()

    private val signedFormat = CsvStatementFormat(
        date = "Date",
        description = "Particulars",
        amounts = AmountColumns.Signed("Amount"),
    )

    @Test
    fun `reads signed amounts, Dr and Cr markers and parentheses`() {
        val options = StatementImportOptions(openingBalance = inr(10_000_00), closingBalance = inr(6_967_50))
        val statement = imported(CsvStatementParser.parse(signedCsv, signedFormat, options))

        assertEquals(
            listOf(
                Direction.DEBIT to inr(1_234_50),
                Direction.CREDIT to inr(320_00),
                Direction.DEBIT to inr(2_000_00),
                Direction.DEBIT to inr(118_00),
            ),
            statement.lines.map { it.direction to it.amount },
        )
    }

    @Test
    fun `rejects a statement whose closing balance doesn't follow`() {
        val options = StatementImportOptions(openingBalance = inr(10_000_00), closingBalance = inr(6_967_49))
        assertEquals(
            StatementProblem.DoesNotBalance(expectedClosing = inr(6_967_50), closing = inr(6_967_49)),
            problem(CsvStatementParser.parse(signedCsv, signedFormat, options)),
        )
    }

    @Test
    fun `without a balance column or given balances nothing can be checked`() {
        assertEquals(StatementProblem.BalancesUnknown, problem(CsvStatementParser.parse(signedCsv, signedFormat)))
    }

    @Test
    fun `a card statement can treat negative amounts as credits`() {
        val card = """
            Date,Description,Amount
            03/01/2026,KESTREL CARD PAYMENT RECEIVED,"-5,000.00"
            04/01/2026,AMBERLINE MART,"1,499.00"
        """.trimIndent()
        val format = CsvStatementFormat(
            date = "Date",
            description = "Description",
            amounts = AmountColumns.Signed("Amount", negativeMeans = Direction.CREDIT),
        )
        val options = StatementImportOptions(openingBalance = inr(0), closingBalance = inr(3_501_00))
        val statement = imported(CsvStatementParser.parse(card, format, options))
        assertEquals(listOf(Direction.CREDIT, Direction.DEBIT), statement.lines.map { it.direction })
    }

    @Test
    fun `reads an amount with a Dr or Cr column and semicolons`() {
        val csv = """
            Value Date;Transaction Details;Amount (INR);Dr / Cr;Balance (INR)
            2026-01-02;IMPS/ZENORA/RAVI;"1,500.00";DR;"8,500.00"
            2026-01-03;INT CREDIT;12.34;Cr;"8,512.34"
        """.trimIndent()
        val format = CsvStatementParser.detect(csv, delimiter = ';')
        assertEquals(AmountColumns.WithIndicator("Amount (INR)", "Dr / Cr"), format?.amounts)

        val statement = imported(CsvStatementParser.parse(csv, format))
        assertEquals(inr(10_000_00), statement.openingBalance)
        assertEquals(inr(8_512_34), statement.closingBalance)
    }

    @Test
    fun `an unknown Dr or Cr value is rejected`() {
        val csv = "Date,Details,Amount,Type\n02/01/2026,X,100.00,Maybe\n"
        assertEquals(StatementProblem.BadIndicator(row = 2, text = "Maybe"), problem(CsvStatementParser.parse(csv)))
    }

    @Test
    fun `a line with both a debit and a credit is ambiguous`() {
        val csv = bankCsv.replace("450.00,,", "450.00,10.00,")
        assertEquals(StatementProblem.AmbiguousAmount(row = 6), problem(CsvStatementParser.parse(csv, bankFormat)))
    }

    @Test
    fun `a line with neither is ambiguous too, but an explicit zero is fine`() {
        val neither = bankCsv.replace("450.00,,", ",,,")
        assertEquals(StatementProblem.AmbiguousAmount(row = 6), problem(CsvStatementParser.parse(neither, bankFormat)))

        val zero = bankCsv.replace("450.00,,", "0.00,,")
        val tea = imported(CsvStatementParser.parse(zero, bankFormat)).lines.first()
        assertEquals(inr(0), tea.amount)
        assertEquals(Direction.DEBIT, tea.direction)
    }

    @Test
    fun `a malformed amount is reported with its row and column`() {
        val csv = bankCsv.replace("\"25,000\"", "\"2,50,00\"")
        assertEquals(
            StatementProblem.BadAmount(row = 8, column = "Withdrawal Amt.", text = "2,50,00"),
            problem(CsvStatementParser.parse(csv, bankFormat)),
        )
    }

    @Test
    fun `a missing column is named`() {
        val format = bankFormat.copy(reference = "UTR")
        assertEquals(
            StatementProblem.HeaderNotFound(missingColumns = listOf("UTR")),
            problem(CsvStatementParser.parse(bankCsv, format)),
        )
    }

    @Test
    fun `a file with no recognisable header is rejected`() {
        assertEquals(
            StatementProblem.HeaderNotFound(emptyList()),
            problem(CsvStatementParser.parse("hello,world\n1,2\n")),
        )
    }

    @Test
    fun `a bad date on the first line is an error, not the end of the table`() {
        val csv = bankCsv.replace("02/01/26,UPI", "2/31/26,UPI")
        assertEquals(
            StatementProblem.BadDate(row = 6, text = "2/31/26"),
            problem(CsvStatementParser.parse(csv, bankFormat)),
        )
    }

    @Test
    fun `a transaction after the footer rejects the file instead of being dropped`() {
        val csv = bankCsv + "\n" + """11/01/26,LATE LINE,,11/01/26,100.00,,"2,04,450.00""""
        assertEquals(StatementProblem.RowAfterTable(row = 11), problem(CsvStatementParser.parse(csv, bankFormat)))
    }

    @Test
    fun `a header with no lines has no transactions`() {
        val csv = "Txn Date,Narration,Chq./Ref.No.,Withdrawal Amt.,Deposit Amt.,Closing Balance\n"
        assertEquals(StatementProblem.NoTransactions, problem(CsvStatementParser.parse(csv, bankFormat)))
    }

    @Test
    fun `identical lines get distinct ids, and the same line in two files the same id`() {
        val twoTeas = """
            Date,Description,Debit,Credit
            02/01/2026,UPI-CHAI CORNER,20.00,
            02/01/2026,UPI-CHAI CORNER,20.00,
        """.trimIndent()
        val options = StatementImportOptions(openingBalance = inr(100_00), closingBalance = inr(60_00))
        val lines = imported(CsvStatementParser.parse(twoTeas, options = options)).lines
        assertNotEquals(lines[0].id, lines[1].id)

        val sameFileAgain = imported(CsvStatementParser.parse("$twoTeas\n", options = options))
        assertEquals(lines.map { it.id }, sameFileAgain.lines.map { it.id })
        assertNotEquals(
            imported(CsvStatementParser.parse(twoTeas, options = options)).id,
            sameFileAgain.id,
        )
    }

    @Test
    fun `the statement id is stable for the same file`() {
        assertEquals(
            imported(CsvStatementParser.parse(bankCsv, bankFormat)).id,
            imported(CsvStatementParser.parse(bankCsv, bankFormat)).id,
        )
    }

    private val withBalanceRows = """
        Date,Narration,Ref No,Debit,Credit,Balance
        01-01-2026,OPENING BALANCE,,,,64300.00
        02-01-2026,NEFT DR-KSTRN260021797633-DEEPAK JOSHI,KSTRN260021797633,25000.00,,39300.00
        03-01-2026,INT.PD SAVINGS,INT0103,,12.50,39312.50
        31-01-2026,CLOSING BALANCE,,,,39312.50
    """.trimIndent()

    @Test
    fun `opening and closing balance rows give the balances and the period, and are not lines`() {
        val statement = imported(CsvStatementParser.parse(withBalanceRows))

        assertEquals(inr(64_300_00), statement.openingBalance)
        assertEquals(inr(39_312_50), statement.closingBalance)
        assertEquals(LocalDate(2026, 1, 1), statement.periodStart)
        assertEquals(LocalDate(2026, 1, 31), statement.periodEnd)
        assertEquals(
            listOf("NEFT DR-KSTRN260021797633-DEEPAK JOSHI", "INT.PD SAVINGS"),
            statement.lines.map {
                it.description
            },
        )
    }

    @Test
    fun `a printed opening balance that contradicts the running balance is rejected`() {
        val wrongOpening = withBalanceRows.replace("64300.00", "64400.00")
        assertEquals(
            StatementProblem.RunningBalanceBroken(row = 3),
            problem(CsvStatementParser.parse(wrongOpening)),
        )
    }

    @Test
    fun `a card statement's owed balances are imported as negative held balances`() {
        val card = """
            Date,Narration,Ref No,Debit,Credit,Balance
            01 Jan 2026,OPENING BALANCE,,,,31480.60
            05 Jan 2026,QUICKBASKET,654637,2439.96,,33920.56
            20 Jan 2026,PAYMENT RECEIVED - THANK YOU,700120000001,,31480.60,2439.96
            31 Jan 2026,CLOSING BALANCE,,,,2439.96
        """.trimIndent()
        val options = StatementImportOptions("7311", balanceSemantics = BalanceSemantics.OWED)
        val statement = imported(CsvStatementParser.parse(card, options = options))

        assertEquals(inr(-31_480_60), statement.openingBalance)
        assertEquals(inr(-2_439_96), statement.closingBalance)
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT), statement.lines.map { it.direction })
        assertEquals(inr(-33_920_56), statement.lines.first().balanceAfter)
        assertTrue(statement.balances)

        // Read as a bank account, the same file's running balance goes the wrong way.
        assertEquals(StatementProblem.RunningBalanceBroken(row = 4), problem(CsvStatementParser.parse(card)))
    }

    @Test
    fun `balance markers mean the same whatever the semantics`() {
        val card = """
            Date,Description,Debit,Credit,Balance
            02/01/2026,AMBERLINE MART,500.00,,300.00 Dr
            03/01/2026,REFUND AMBERLINE MART,,800.00,500.00 Cr
        """.trimIndent()
        val options = StatementImportOptions(balanceSemantics = BalanceSemantics.OWED)
        val statement = imported(CsvStatementParser.parse(card, options = options))
        assertEquals(inr(200_00), statement.openingBalance)
        assertEquals(inr(500_00), statement.closingBalance)
    }

    // QA-12 (#243): balance-label rows in amount columns, and files cut short.

    @Test
    fun `an opening balance printed in the Credit column is the opening balance, not income`() {
        val csv = """
            Date,Description,Debit,Credit,Balance
            01/11/2026,Opening Balance,,50000.00,50000.00
            03/11/2026,KESTREL MART,1200.00,,48800.00
        """.trimIndent()
        val statement = imported(CsvStatementParser.parse(csv))

        assertEquals(inr(50_000_00), statement.openingBalance)
        assertEquals(inr(48_800_00), statement.closingBalance)
        assertEquals(listOf("KESTREL MART"), statement.lines.map { it.description })
        assertEquals(LocalDate(2026, 11, 1), statement.periodStart)
    }

    @Test
    fun `without a balance column the balance rows' amounts are the printed balances`() {
        val csv = """
            Date,Description,Debit,Credit
            01/11/2026,Opening Balance,,50000.00
            03/11/2026,KESTREL MART,1200.00,
            30/11/2026,Closing Balance,,48800.00
        """.trimIndent()
        val statement = imported(CsvStatementParser.parse(csv))

        assertEquals(inr(50_000_00), statement.openingBalance)
        assertEquals(inr(48_800_00), statement.closingBalance)
        assertEquals(1, statement.lines.size)
        assertEquals(Direction.DEBIT, statement.lines.single().direction)
    }

    @Test
    fun `a card's total amount due in the Debit column is its closing balance, not a spend`() {
        val csv = """
            Date,Description,Debit,Credit
            01/11/2026,Previous Balance,3000.00,
            05/11/2026,ZENORA BOOKS,450.00,
            10/11/2026,PAYMENT RECEIVED - THANK YOU,,3000.00
            30/11/2026,Total Amount Due,12450.00,
        """.trimIndent()
        val options = StatementImportOptions(balanceSemantics = BalanceSemantics.OWED)

        // The due amount doesn't follow from the lines: the file is wrong, so nothing is imported.
        assertTrue(problem(CsvStatementParser.parse(csv, options = options)) is StatementProblem.DoesNotBalance)

        val statement = imported(CsvStatementParser.parse(csv.replace("12450.00", "450.00"), options = options))
        assertEquals(inr(-3_000_00), statement.openingBalance)
        assertEquals(inr(-450_00), statement.closingBalance)
        assertEquals(listOf("ZENORA BOOKS", "PAYMENT RECEIVED - THANK YOU"), statement.lines.map { it.description })
    }

    @Test
    fun `an unreadable amount on a balance row is reported`() {
        val csv = """
            Date,Description,Debit,Credit
            01/11/2026,Opening Balance,,50000.00
            03/11/2026,KESTREL MART,1200.00,
            30/11/2026,Closing Balance,,48 8OO
        """.trimIndent()
        assertEquals(StatementProblem.BadAmount(4, "Credit", "48 8OO"), problem(CsvStatementParser.parse(csv)))
    }

    @Test
    fun `a file cut short in its last row is rejected, not imported with a shortened amount`() {
        // "2000.00,,46000.00" cut after "20": imported, the rent would have been 20.
        val csv = """
            Date,Description,Debit,Credit,Balance
            01/11/2026,Opening Balance,,,50000.00
            02/11/2026,KESTREL MART,2000.00,,48000.00
            04/11/2026,ZENORA RENT,20
        """.trimIndent()
        assertEquals(StatementProblem.CutShort(row = 4), problem(CsvStatementParser.parse(csv)))
    }

    @Test
    fun `a file cut short inside a quoted amount is rejected`() {
        val cut = bankCsv.substringBefore("\"25,000\"") + "\"25,0"
        assertEquals(StatementProblem.CutShort(row = 8), problem(CsvStatementParser.parse(cut, bankFormat)))
    }

    @Test
    fun `rows after the last running balance need a printed closing balance`() {
        val csv = """
            Date,Description,Debit,Credit,Balance
            01/11/2026,Opening Balance,,,50000.00
            02/11/2026,KESTREL MART,1000.00,,49000.00
            04/11/2026,ZENORA RENT,20,,
        """.trimIndent()
        assertEquals(StatementProblem.Unchecked(row = 4), problem(CsvStatementParser.parse(csv)))

        val withClosing = "$csv\n30/11/2026,Closing Balance,,,48980.00"
        assertEquals(inr(48_980_00), imported(CsvStatementParser.parse(withClosing)).closingBalance)
    }
}
