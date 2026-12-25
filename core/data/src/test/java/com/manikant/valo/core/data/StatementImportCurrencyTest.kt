package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.data.statement.StatementRead
import com.manikant.valo.core.model.InstrumentType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** QA-09 through the repository: the reader is asked for the home currency, never a fixed INR. */
@OptIn(ExperimentalCoroutinesApi::class)
class StatementImportCurrencyTest {

    private val reader = FakeStatementReader(StatementRead.Failed(ImportProblem.NoTransactions))

    private fun TestScope.repository(home: Currency) = DefaultPipelineRepository(
        regions = INDIA_PACKS,
        fixtureRegions = INDIA,
        homeCurrency = { home },
        store = FakeLedgerStore(),
        sources = emptyList(),
        fixtureFiles = TestFixtures.files,
        statementReader = reader,
        scope = backgroundScope,
        workDispatcher = StandardTestDispatcher(testScheduler),
    )

    @Test
    fun `a statement for a new account is read in the home currency`() = runTest {
        val repository = repository(Currency.EUR)
        runCurrent()
        repository.importStatement(CSV, null, StatementTarget.New(InstrumentType.BNPL, "Zenora"))
        repository.importStatement(CSV, null, StatementTarget.ByNumber(InstrumentType.BANK_ACCOUNT, "4417"))
        assertEquals(listOf(Currency.EUR, Currency.EUR), reader.currencies)
    }

    private companion object {
        val CSV = PickedFile("content://statements/uk", "statement.csv", isPdf = false)
    }
}
