package com.manikant.valo.feature.onboarding.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.AccountQuestion
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.ImportedStatement
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementAccount
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.feature.onboarding.impl.steps.ImportStatus
import com.manikant.valo.feature.onboarding.impl.steps.NewAccount
import com.manikant.valo.feature.onboarding.impl.steps.StatementImporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/** O-08 and C-04's statement import: honest status and the "which account?" answer (#243 QA-04). */
@OptIn(ExperimentalCoroutinesApi::class)
class StatementImporterTest {

    private val pipeline = FakePipeline(FakeSources(sms = false))
    private val file = PickedFile("content://downloads/kestrel-nov.csv", "kestrel-nov.csv", isPdf = false)
    private val kestrel = Instrument(
        "i-4821",
        InstrumentType.BANK_ACCOUNT,
        "Kestrel Bank",
        "4821",
        "Kestrel Bank ••4821",
        null,
        null,
        null,
        false,
    )

    /** Runs each import at once, outside the test's own scope. */
    private fun TestScope.importer() =
        StatementImporter(pipeline, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

    @Test
    fun `a file with no number asks which account, and the picked account gets it`() = runTest {
        val scoped = importer()
        pipeline.importOutcome =
            StatementImportOutcome.NeedsAccount(StatementAccount(), AccountQuestion.NO_NUMBER, listOf(kestrel))

        scoped.import(file, InstrumentType.BANK_ACCOUNT)

        val asked = scoped.status.value as ImportStatus.ChooseAccount
        assertEquals(AccountQuestion.NO_NUMBER, asked.question)
        assertEquals(listOf(kestrel), asked.accounts)
        assertEquals(StatementTarget.ByNumber(InstrumentType.BANK_ACCOUNT, null), pipeline.targets.single())

        pipeline.importOutcome =
            StatementImportOutcome.Imported(statement(), added = 2, matched = 1, alreadyImported = 3)
        scoped.useAccount(asked, kestrel)

        assertEquals(StatementTarget.Existing("i-4821", InstrumentType.BANK_ACCOUNT), pipeline.targets.last())
        assertEquals(listOf(null, null), pipeline.passwords)
        assertEquals(
            ImportStatus.Imported(account = null, added = 2, matched = 1, alreadyImported = 3),
            scoped.status.value,
        )
    }

    @Test
    fun `an added account is imported as Added with its kind, name and number`() = runTest {
        val importer = importer()
        pipeline.importOutcome = StatementImportOutcome.NeedsAccount(
            StatementAccount("1049", InstrumentType.CREDIT_CARD),
            AccountQuestion.OTHER_KIND,
            emptyList(),
        )
        importer.import(file, InstrumentType.BANK_ACCOUNT)
        val asked = importer.status.value as ImportStatus.ChooseAccount
        assertEquals(
            "the file says card, so a new account starts as a card",
            InstrumentType.CREDIT_CARD,
            asked.suggestedType,
        )

        importer.addAccount(asked, NewAccount(InstrumentType.CREDIT_CARD, "  Zenora Card ", "1049"))

        assertEquals(StatementTarget.Added(InstrumentType.CREDIT_CARD, "Zenora Card", "1049"), pipeline.targets.last())
    }

    @Test
    fun `a rejected import says why, and cancelling the question forgets the file`() = runTest {
        val importer = importer()
        pipeline.importOutcome = StatementImportOutcome.Failed(ImportProblem.CutShort(row = 14))

        importer.import(file, InstrumentType.BANK_ACCOUNT)
        assertEquals(ImportStatus.Failed(ImportProblem.CutShort(row = 14), pdf = false), importer.status.value)

        pipeline.importOutcome =
            StatementImportOutcome.NeedsAccount(StatementAccount(), AccountQuestion.NO_NUMBER, emptyList())
        importer.import(file, InstrumentType.BANK_ACCOUNT)
        importer.dismiss()
        assertEquals(ImportStatus.Idle, importer.status.value)
        assertEquals(1, pipeline.discarded)
    }

    private fun statement() = ImportedStatement(
        id = "s1",
        name = file.name,
        instrumentId = "i-4821",
        instrumentType = InstrumentType.BANK_ACCOUNT,
        periodStart = LocalDate(2026, 11, 1),
        periodEnd = LocalDate(2026, 11, 30),
        openingBalance = Money(0, Currency.INR),
        closingBalance = Money(0, Currency.INR),
        lines = 6,
        matched = 1,
        added = 2,
        rejected = false,
    )
}
