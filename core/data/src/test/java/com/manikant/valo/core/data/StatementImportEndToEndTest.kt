package com.manikant.valo.core.data

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.capture.statements.PdfStatementImporter
import com.manikant.valo.capture.statements.StatementImporter
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.AccountQuestion
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementAccount
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.data.statement.ImporterStatementReader
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * Statement import on the real path (#243 QA-04, QA-05, QA-12, QA-28): a file as the picker hands
 * it over, read by the real CSV importer, into the real repository and ledger, then a restart.
 * Synthetic files from fictional banks only.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class StatementImportEndToEndTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val store = FakeLedgerStore()

    private fun TestScope.repository(): DefaultPipelineRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val io = StandardTestDispatcher(testScheduler)
        return DefaultPipelineRepository(
            regions = INDIA_PACKS,
            fixtureRegions = INDIA,
            homeCurrency = { Currency.INR },
            store = store,
            sources = emptyList(),
            fixtureFiles = TestFixtures.files,
            statementReader = ImporterStatementReader(
                StatementImporter(context, io),
                PdfStatementImporter(context, io),
            ),
            scope = backgroundScope,
            workDispatcher = StandardTestDispatcher(testScheduler),
        )
    }

    /** [csv] saved where the picker would hand it over from. */
    private fun picked(name: String, csv: String): PickedFile {
        val file = folder.newFile(name).apply { writeText(csv) }
        return PickedFile(Uri.fromFile(file).toString(), name, isPdf = false)
    }

    private fun inr(paise: Long) = Money(paise, Currency.INR)

    @Test
    fun `a bank CSV finds no account, the user adds it, and its line lands in the ledger`() = runTest {
        // QA-04's repro: opening and closing rows and one credit line. It used to say "Imported 1
        // line." and add nothing.
        val repository = repository()
        val file = picked("kestrel-nov.csv", BANK_CSV)

        val asked = repository.importStatement(file, null, BY_BANK) as StatementImportOutcome.NeedsAccount
        assertEquals(StatementAccount("4821", InstrumentType.BANK_ACCOUNT), asked.printed)
        assertEquals(AccountQuestion.UNKNOWN_NUMBER, asked.question)

        val added = StatementTarget.Added(InstrumentType.BANK_ACCOUNT, "Kestrel Savings", "4821")
        val imported = repository.importStatement(file, null, added) as StatementImportOutcome.Imported

        assertEquals(1, imported.added)
        val ledger = repository.state.value.ledger
        val account = ledger.instruments.single()
        assertEquals(InstrumentType.BANK_ACCOUNT to "Kestrel Savings", account.type to account.label)
        val salary = ledger.transactions.single()
        assertEquals(
            Triple(inr(25_000_00), Direction.CREDIT, account.id),
            Triple(salary.amount, salary.direction, salary.instrumentId),
        )
        assertEquals(inr(75_000_00), imported.statement.closingBalance)

        // A restart rebuilds the same ledger from what was stored.
        val restarted = repository()
        runCurrent()
        assertEquals(ledger.transactions, restarted.state.value.ledger.transactions)
        assertEquals("Kestrel Savings", restarted.state.value.ledger.instruments.single().label)
    }

    @Test
    fun `an overlapping export of the same account goes on it at once, each shared line once`() = runTest {
        val repository = repository()
        val first = picked("kestrel-nov.csv", BANK_CSV)
        repository.importStatement(first, null, BY_BANK)
        repository.importStatement(
            first,
            null,
            StatementTarget.Added(InstrumentType.BANK_ACCOUNT, "Kestrel Savings", "4821"),
        )

        val overlap = picked("kestrel-nov-dec.csv", BANK_CSV_OVERLAP)
        val imported = repository.importStatement(overlap, null, BY_BANK) as StatementImportOutcome.Imported
        val again = repository.importStatement(overlap, null, BY_BANK) as StatementImportOutcome.Imported

        assertEquals(Triple(1, 0, 1), Triple(imported.added, imported.matched, imported.alreadyImported))
        assertEquals(Triple(0, 0, 2), Triple(again.added, again.matched, again.alreadyImported))
        assertEquals(listOf(25_000_00L, 1_800_00L), repository.state.value.ledger.transactions.map { it.amount.minor })
    }

    @Test
    fun `a card statement from the bank button asks, and imported as a card its spends stay spends`() = runTest {
        // QA-28: read as a bank account's, the spends would turn into income.
        val repository = repository()
        val file = picked("zenora-card-nov.csv", CARD_CSV)

        val asked = repository.importStatement(file, null, BY_BANK) as StatementImportOutcome.NeedsAccount
        assertEquals(AccountQuestion.OTHER_KIND, asked.question)
        assertTrue(repository.state.value.ledger.transactions.isEmpty())

        val card = StatementTarget.Added(InstrumentType.CREDIT_CARD, "Zenora Card", asked.printed.last4)
        val imported = repository.importStatement(file, null, card) as StatementImportOutcome.Imported

        val ledger = repository.state.value.ledger
        assertEquals(InstrumentType.CREDIT_CARD, ledger.instruments.single().type)
        assertEquals("1049", ledger.instruments.single().last4)
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT), ledger.transactions.map { it.direction })
        assertEquals(inr(-450_00), imported.statement.closingBalance)
    }

    @Test
    fun `balance rows in amount columns are not transactions, and a cut file says where`() = runTest {
        // QA-12 on the real path.
        val repository = repository()
        val opening = picked("opening-in-credit.csv", OPENING_IN_CREDIT)
        repository.importStatement(opening, null, BY_BANK)
        val imported = repository.importStatement(
            opening,
            null,
            StatementTarget.Added(InstrumentType.BANK_ACCOUNT, "Kestrel Current", null),
        ) as StatementImportOutcome.Imported
        assertEquals(1, imported.statement.lines)
        assertEquals(listOf(Direction.DEBIT), repository.state.value.ledger.transactions.map { it.direction })

        val cut = picked("cut.csv", OPENING_IN_CREDIT + "\n05/11/2026,ZENORA RENT,20")
        assertEquals(
            StatementImportOutcome.Failed(ImportProblem.CutShort(row = 4)),
            repository.importStatement(cut, null, BY_BANK),
        )
    }

    private companion object {
        val BY_BANK = StatementTarget.ByNumber(InstrumentType.BANK_ACCOUNT, last4 = null)

        val BANK_CSV = """
            Kestrel Bank,Savings account statement
            Account No,XXXXXXXX4821
            Date,Description,Debit,Credit,Balance
            01/11/2026,Opening Balance,,,50000.00
            03/11/2026,NEFT CR-TIDEWELL LABS-SALARY NOV,,25000.00,75000.00
            30/11/2026,Closing Balance,,,75000.00
        """.trimIndent()

        /** The same account's next export, starting with November's salary again. */
        val BANK_CSV_OVERLAP = """
            Kestrel Bank,Savings account statement
            Account No,XXXXXXXX4821
            Date,Description,Debit,Credit,Balance
            01/11/2026,Opening Balance,,,50000.00
            03/11/2026,NEFT CR-TIDEWELL LABS-SALARY NOV,,25000.00,75000.00
            04/12/2026,UPI-AMBERLINE MART,1800.00,,73200.00
            31/12/2026,Closing Balance,,,73200.00
        """.trimIndent()

        val CARD_CSV = """
            Zenora Card Services
            Card Number: 4375 XXXX XXXX 1049
            Date,Description,Debit,Credit
            01/11/2026,Previous Balance,3000.00,
            05/11/2026,ZENORA BOOKS,450.00,
            10/11/2026,PAYMENT RECEIVED - THANK YOU,,3000.00
            30/11/2026,Total Amount Due,450.00,
        """.trimIndent()

        val OPENING_IN_CREDIT = """
            Date,Description,Debit,Credit,Balance
            01/11/2026,Opening Balance,,50000.00,50000.00
            03/11/2026,KESTREL MART,1200.00,,48800.00
        """.trimIndent()
    }
}
