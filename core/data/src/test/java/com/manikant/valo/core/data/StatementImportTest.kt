package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.data.pipeline.StatementTarget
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

    /** A Kestrel Bank account statement of debits [lines], opening at 20,000. */
    private fun statement(id: String, lines: List<StatementLine>): Statement {
        val opening = Money(20_000_00, Currency.INR)
        return Statement(
            id = id,
            instrumentLast4 = KESTREL.last4,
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
