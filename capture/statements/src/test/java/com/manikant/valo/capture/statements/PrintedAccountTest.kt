package com.manikant.valo.capture.statements

import com.manikant.valo.core.model.InstrumentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The account a statement file prints (QA-04, QA-28 in #243). Fictional banks and numbers only. */
class PrintedAccountTest {

    @Test
    fun `reads a masked account number from a CSV preamble`() {
        val csv = """
            Kestrel Bank,Statement of account
            Account No,XXXXXXXX4821
            Period,01/11/2026 to 30/11/2026
            Date,Description,Debit,Credit,Balance
            01/11/2026,Opening Balance,,,50000.00
            03/11/2026,NEFT TO A/C XX9876 ZENORA,1200.00,,48800.00
        """.trimIndent()

        assertEquals(PrintedAccount("4821", InstrumentType.BANK_ACCOUNT), StatementFile.csv(csv).printed)
    }

    @Test
    fun `a card statement's number and wording make it a card`() {
        val csv = """
            Zenora Card Services
            Card Number: 4375 XXXX XXXX 1049
            Date,Description,Debit,Credit
            01/11/2026,Previous Balance,3000.00,
            05/11/2026,ZENORA BOOKS,450.00,
            30/11/2026,Total Amount Due,450.00,
        """.trimIndent()

        assertEquals(PrintedAccount("1049", InstrumentType.CREDIT_CARD), StatementFile.csv(csv).printed)
    }

    @Test
    fun `a total amount due row makes a file without a number a card's`() {
        val csv = """
            Date,Description,Debit,Credit
            01/11/2026,Previous Balance,3000.00,
            30/11/2026,Total Amount Due,3000.00,
        """.trimIndent()

        assertEquals(PrintedAccount(null, InstrumentType.CREDIT_CARD), StatementFile.csv(csv).printed)
    }

    @Test
    fun `narrations naming other accounts and cards are not read`() {
        val csv = """
            Date,Description,Debit,Credit,Balance
            01/11/2026,Opening Balance,,,50000.00
            03/11/2026,CREDIT CARD PAYMENT CARD NO XXXX1049,1200.00,,48800.00
            04/11/2026,NEFT TO A/C XX9876,800.00,,48000.00
        """.trimIndent()

        assertEquals(PrintedAccount.NONE, StatementFile.csv(csv).printed)
    }

    @Test
    fun `reads the number and kind from a PDF's lines above the table`() {
        val pages = listOf(
            """
            Kestrel Bank
            Savings Account Statement
            A/c No. : 50100012344821   IFSC: KSTR0000123
            Date Narration Withdrawal Deposit Balance
            03-11-2026 NEFT TO A/C XX9876 1,200.00 48,800.00
            """.trimIndent(),
        )

        assertEquals(PrintedAccount("4821", InstrumentType.BANK_ACCOUNT), StatementFile.pdf(pages).printed)
    }

    @Test
    fun `reads label variants`() {
        listOf(
            "Account Number: 1234 5678 4821",
            "Acct # ****4821",
            "A/C NO 000000004821",
            "Account No. •••• 4821",
        ).forEach { line ->
            assertEquals(line, "4821", PrintedAccountReader.read(listOf(line)).last4)
        }
        listOf("Account Name: Asha Verma", "Account Type: Savings", "Statement Date 30/11/2026").forEach { line ->
            assertEquals(line, null, PrintedAccountReader.read(listOf(line)).last4)
        }
    }

    @Test
    fun `a file with no account wording says nothing`() {
        val printed = StatementFile.csv("Date,Description,Amount\n01/11/2026,KESTREL MART,-120.00").printed
        assertTrue(printed.last4 == null && printed.type == null)
    }
}
