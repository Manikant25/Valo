package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.AccountQuestion
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementAccount
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.data.statement.StatementRead
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.StatementLine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Statement imports through the repository: overlaps, re-imports, and inputs that break the build. Synthetic data. */
@OptIn(ExperimentalCoroutinesApi::class)
class StatementImportTest {

    private val store = FakeLedgerStore()
    private val reader = FakeStatementReader()

    private fun TestScope.repository() = DefaultPipelineRepository(
        regions = INDIA_PACKS,
        fixtureRegions = INDIA,
        homeCurrency = { Currency.INR },
        store = store,
        sources = emptyList(),
        fixtureFiles = TestFixtures.files,
        statementReader = reader,
        scope = backgroundScope,
        workDispatcher = StandardTestDispatcher(testScheduler),
    )

    private suspend fun DefaultPipelineRepository.import(statement: Statement, name: String = "kestrel.csv") =
        reader.returns(statement).let {
            importStatement(PickedFile("content://downloads/$name", name, isPdf = false), null, KESTREL)
        }

    @Test
    fun `overlapping statements import every shared line once`() = runTest {
        // QA-05 (#243): this used to crash the rebuild, and the stored input broke every later one.
        val repository = repository()

        val first = repository.import(statement("nov", listOf(TEA, RENT)))
        val second = repository.import(statement("nov-dec", listOf(TEA, RENT, FUEL)), name = "kestrel-2.csv")

        assertTrue(first is StatementImportOutcome.Imported)
        assertTrue(second is StatementImportOutcome.Imported)
        val ledger = repository.state.value.ledger
        assertEquals(listOf(50_00L, 9_000_00L, 1_500_00L), ledger.transactions.map { it.amount.minor })
        assertFalse(repository.state.value.statements.any { it.rejected })
    }

    @Test
    fun `re-importing the same statement changes nothing`() = runTest {
        val repository = repository()
        val november = statement("nov", listOf(TEA, RENT))
        repository.import(november)
        val before = repository.state.value.ledger

        repository.import(november)

        assertEquals(before.transactions, repository.state.value.ledger.transactions)
        assertEquals(1, repository.state.value.statements.size)
    }

    @Test
    fun `a statement that breaks the build is taken back and never stored`() = runTest {
        val repository = repository()
        repository.import(statement("nov", listOf(TEA)))
        val inputsBefore = store.inputs.toMap()
        val ledgerBefore = repository.state.value.ledger

        // Lines in dollars against rupee balances: the ledger can't add them up.
        val broken = statement("bad", listOf(TEA)).let { good ->
            good.copy(lines = good.lines.map { it.copy(id = "usd", amount = Money(it.amount.minor, Currency.USD)) })
        }
        val outcome = repository.import(broken, name = "broken.csv")

        assertTrue((outcome as StatementImportOutcome.Failed).problem is ImportProblem.Other)
        assertEquals(inputsBefore, store.inputs.toMap())
        assertEquals(ledgerBefore, repository.state.value.ledger)
        assertEquals(listOf("nov"), repository.state.value.statements.map { it.id })

        // Later imports, and a restart's rebuild from what was stored, still work.
        assertTrue(repository.import(statement("dec", listOf(FUEL)), "dec.csv") is StatementImportOutcome.Imported)
        val restarted = repository()
        runCurrent()
        assertEquals(2, restarted.state.value.ledger.transactions.size)
        assertFalse(restarted.state.value.restored)
    }

    // QA-04 / QA-28 (#243): the account is found, or the user picks or adds it.

    private val picked = PickedFile("content://downloads/kestrel-nov.csv", "kestrel-nov.csv", isPdf = false)

    private suspend fun DefaultPipelineRepository.importFound(type: InstrumentType = InstrumentType.BANK_ACCOUNT) =
        importStatement(picked, null, StatementTarget.ByNumber(type, last4 = null))

    @Test
    fun `a number no account has asks which account, then the added account gets the statement`() = runTest {
        val repository = repository()
        reader.printed = StatementAccount("4821", InstrumentType.BANK_ACCOUNT)
        reader.returns(statement("nov", listOf(TEA, RENT), last4 = null))

        val asked = repository.importFound() as StatementImportOutcome.NeedsAccount

        assertEquals(AccountQuestion.UNKNOWN_NUMBER, asked.question)
        assertEquals(StatementAccount("4821", InstrumentType.BANK_ACCOUNT), asked.printed)
        assertTrue(repository.state.value.ledger.transactions.isEmpty())
        assertTrue(store.inputs.isEmpty())

        val added = StatementTarget.Added(InstrumentType.BANK_ACCOUNT, "Kestrel Savings", "4821")
        val imported = repository.importStatement(picked, null, added) as StatementImportOutcome.Imported

        assertEquals(1, reader.opens) // the file was kept, not opened (or its password asked) again
        assertEquals(2, imported.added)
        val account = repository.state.value.ledger.instruments.single()
        assertEquals(
            Triple("i-4821", "Kestrel Savings", InstrumentType.BANK_ACCOUNT),
            Triple(account.id, account.label, account.type),
        )
        assertTrue(account.confirmedByUser)
        assertEquals(listOf("i-4821", "i-4821"), repository.state.value.ledger.transactions.map { it.instrumentId })

        // The next statement that prints the number goes straight onto it.
        reader.returns(statement("dec", listOf(FUEL), last4 = null))
        val next = repository.importFound() as StatementImportOutcome.Imported
        assertEquals("i-4821", next.statement.instrumentId)
    }

    @Test
    fun `a file with no number asks, and the account picked gets it`() = runTest {
        val repository = repository()
        repository.import(statement("nov", listOf(TEA)))
        reader.printed = StatementAccount()
        reader.returns(statement("dec", listOf(FUEL), last4 = null))

        val asked = repository.importFound() as StatementImportOutcome.NeedsAccount
        assertEquals(AccountQuestion.NO_NUMBER, asked.question)
        val account = asked.accounts.single()

        val imported = repository.importStatement(picked, null, StatementTarget.Existing(account.id, account.type))
        assertEquals(account.id, (imported as StatementImportOutcome.Imported).statement.instrumentId)
        assertEquals(InstrumentType.BANK_ACCOUNT to "4821", reader.reads.last())
    }

    @Test
    fun `a card's statement from the bank button asks, and is read as a card's`() = runTest {
        val repository = repository()
        reader.printed = StatementAccount("1049", InstrumentType.CREDIT_CARD)
        reader.returns(statement("card", listOf(TEA), last4 = null))

        val asked = repository.importFound(InstrumentType.BANK_ACCOUNT) as StatementImportOutcome.NeedsAccount

        assertEquals(AccountQuestion.OTHER_KIND, asked.question)
        assertTrue("nothing read as a bank account's", reader.reads.isEmpty())
        repository.importStatement(
            picked,
            null,
            StatementTarget.Added(InstrumentType.CREDIT_CARD, "Zenora Card", "1049"),
        )
        assertEquals(listOf(InstrumentType.CREDIT_CARD to "1049"), reader.reads)
        assertEquals(InstrumentType.CREDIT_CARD, repository.state.value.ledger.instruments.single().type)
    }

    @Test
    fun `a file that can't be read says so before asking which account`() = runTest {
        val repository = repository()
        reader.result = StatementRead.Failed(ImportProblem.BadDate(row = 7, text = "31/02/2026"))

        assertEquals(
            StatementImportOutcome.Failed(ImportProblem.BadDate(row = 7, text = "31/02/2026")),
            repository.importFound(),
        )
    }

    @Test
    fun `a statement the ledger can't place is reported, not kept, and an added account is undone`() = runTest {
        val repository = repository()
        reader.returns(statement("nov", listOf(TEA), last4 = null))

        val gone = repository.importStatement(
            picked,
            null,
            StatementTarget.Existing("i-gone", InstrumentType.BANK_ACCOUNT),
        )

        assertEquals(StatementImportOutcome.Failed(ImportProblem.AccountNotFound), gone)
        assertTrue(repository.state.value.statements.isEmpty())
        assertTrue(store.inputs.isEmpty())

        reader.result =
            StatementRead.Failed(ImportProblem.DoesNotBalance(Money(1, Currency.INR), Money(2, Currency.INR)))
        repository.importStatement(picked, null, StatementTarget.Added(InstrumentType.BANK_ACCOUNT, "Kestrel", "4821"))
        assertTrue(store.choices.isEmpty())
    }

    @Test
    fun `an overlapping statement says what was new and what was already imported`() = runTest {
        val repository = repository()
        repository.import(statement("nov", listOf(TEA, RENT)))

        val overlap = repository.import(statement("nov-dec", listOf(TEA, RENT, FUEL)), name = "kestrel-2.csv")
        val again = repository.import(statement("nov-dec", listOf(TEA, RENT, FUEL)), name = "kestrel-2.csv")

        assertEquals(Triple(1, 0, 2), (overlap as StatementImportOutcome.Imported).counts())
        assertEquals(Triple(0, 0, 3), (again as StatementImportOutcome.Imported).counts())
    }

    private fun StatementImportOutcome.Imported.counts() = Triple(added, matched, alreadyImported)

    /** A Kestrel Bank account statement of debits [lines], opening at 20,000. */
    private fun statement(id: String, lines: List<StatementLine>, last4: String? = KESTREL.last4): Statement {
        val opening = Money(20_000_00, Currency.INR)
        return Statement(
            id = id,
            instrumentLast4 = last4,
            periodStart = lines.minOf { it.date },
            periodEnd = lines.maxOf { it.date },
            openingBalance = opening,
            closingBalance = opening - Money(lines.sumOf { it.amount.minor }, Currency.INR),
            lines = lines,
        )
    }

    private companion object {
        val KESTREL = StatementTarget.ByNumber(InstrumentType.BANK_ACCOUNT, "4821")

        fun debit(id: String, date: LocalDate, paise: Long, description: String) =
            StatementLine(id, date, description, Money(paise, Currency.INR), Direction.DEBIT, null, null)

        val TEA = debit("tea", LocalDate(2026, 11, 10), 50_00, "KESTREL CAFE")
        val RENT = debit("rent", LocalDate(2026, 11, 20), 9_000_00, "ZENORA RENT")
        val FUEL = debit("fuel", LocalDate(2026, 12, 3), 1_500_00, "HIGHWAY FUELS")
    }
}
