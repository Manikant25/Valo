package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.fixture.DirectoryFixtureFiles
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementAccount
import com.manikant.valo.core.data.statement.OpenedStatement
import com.manikant.valo.core.data.statement.StatementOpen
import com.manikant.valo.core.data.statement.StatementRead
import com.manikant.valo.core.data.statement.StatementReader
import com.manikant.valo.core.database.LedgerStore
import com.manikant.valo.core.database.StoredInput
import com.manikant.valo.core.database.StoredLedger
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.TransactionSource
import com.manikant.valo.core.model.fx.FxRate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.datetime.LocalDate
import java.io.File
import kotlin.time.Instant

/**
 * The database, in memory. Like the real one it can be locked (as after a restart): then [open]
 * waits for [unlock], fails [openFailures] more times, and every read or write fails until it has
 * opened.
 */
class FakeLedgerStore : LedgerStore {
    var ledger = StoredLedger.EMPTY
    val templates = linkedMapOf<String, LearnedTemplate>()
    var storedRules = emptyList<Rule>()
    val choices = sortedMapOf<String, InstrumentChoice>()
    val edits = sortedMapOf<String, TransactionEdit>()
    val manual = mutableListOf<FxRate>()
    val inputs = sortedMapOf<String, StoredInput>()
    var clears = 0
    var ledgerClears = 0
    var replaces = 0
    var openFailures = 0
    private var isOpen = true
    private var unlocked = CompletableDeferred(Unit)

    /** Closes the database until [unlock], as when the process restarts. */
    fun lock() {
        isOpen = false
        unlocked = CompletableDeferred()
    }

    fun unlock() {
        unlocked.complete(Unit)
    }

    override suspend fun open() {
        unlocked.await()
        if (openFailures > 0) {
            openFailures--
            throw IllegalStateException("The database key can't be read yet")
        }
        isOpen = true
    }

    override suspend fun replaceLedger(ledger: StoredLedger) {
        checkOpen()
        replaces++
        this.ledger = ledger
    }

    override suspend fun loadLedger() = ledger.also { checkOpen() }

    override suspend fun learnedTemplates() = templates.values.toList().also { checkOpen() }

    override suspend fun saveLearnedTemplate(template: LearnedTemplate) {
        checkOpen()
        templates[template.id] = template
    }

    override suspend fun rules() = storedRules.also { checkOpen() }

    override suspend fun replaceRules(rules: List<Rule>) {
        checkOpen()
        storedRules = rules
    }

    override suspend fun instrumentChoices() = choices.values.toList().also { checkOpen() }

    override suspend fun manualRates() = manual.toList().also { checkOpen() }

    override suspend fun saveManualRate(rate: FxRate) {
        checkOpen()
        manual.removeAll { it.date == rate.date && setOf(it.from, it.to) == setOf(rate.from, rate.to) }
        manual += rate
    }

    override suspend fun deleteManualRate(from: Currency, to: Currency, day: LocalDate) {
        checkOpen()
        manual.removeAll { it.date == day && setOf(it.from, it.to) == setOf(from, to) }
    }

    override suspend fun transactionEdits() = edits.values.toList().also { checkOpen() }

    override suspend fun saveTransactionEdit(edit: TransactionEdit) {
        checkOpen()
        edits[edit.transactionId] = edit
    }

    override suspend fun deleteTransactionEdit(transactionId: String) {
        checkOpen()
        edits.remove(transactionId)
    }

    override suspend fun saveInstrumentChoice(choice: InstrumentChoice) {
        checkOpen()
        choices[choice.instrumentId] = choice
    }

    override suspend fun deleteInstrumentChoice(instrumentId: String) {
        checkOpen()
        choices.remove(instrumentId)
    }

    override suspend fun ledgerInputs() = inputs.values.toList().also { checkOpen() }

    override suspend fun saveLedgerInputs(inputs: List<StoredInput>) {
        checkOpen()
        inputs.forEach { this.inputs[it.id] = it }
    }

    private fun checkOpen() = check(isOpen) { "The database isn't open" }

    /**
     * Makes a stored persona look as an older build stored it, naming no persona: a restart then
     * shows it as stored instead of reading the persona again (P-1). For tests that use a persona
     * as a stored ledger to test the restore itself.
     */
    fun keepPersonaAsStored() {
        inputs["fixture"]?.let { inputs["fixture"] = it.copy(body = "{}") }
    }

    /** Replaces everything with what [other] holds, as restoring its backup does. */
    fun restoreFrom(other: FakeLedgerStore) {
        ledger = other.ledger
        templates.clear()
        templates.putAll(other.templates)
        storedRules = other.storedRules
        choices.clear()
        choices.putAll(other.choices)
        edits.clear()
        edits.putAll(other.edits)
        manual.clear()
        manual += other.manual
        inputs.clear()
        inputs.putAll(other.inputs)
    }

    override suspend fun clearLedger() {
        checkOpen()
        ledgerClears++
        ledger = StoredLedger.EMPTY
        templates.clear()
        storedRules = emptyList()
        choices.clear()
        edits.clear()
        inputs.clear()
    }

    override suspend fun clearAll() {
        checkOpen()
        clears++
        ledger = StoredLedger.EMPTY
        templates.clear()
        storedRules = emptyList()
        choices.clear()
        edits.clear()
        inputs.clear()
        manual.clear()
    }
}

/** A capture source with a fixed history and a live feed the test pushes into. */
class FakeSource(
    override val sourceType: SourceType,
    private val history: List<RawMessage> = emptyList(),
    override val requiredPermissions: List<String> = emptyList(),
) : TransactionSource {
    val liveFeed = MutableSharedFlow<RawMessage>()
    var backfillCalls = 0

    override fun live(): Flow<RawMessage> = liveFeed

    override fun backfill(newerThan: Instant?, olderThan: Instant?): Flow<RawMessage> {
        backfillCalls++
        return history.sortedByDescending { it.receivedAt }.asFlow()
    }

    override fun hasAccess() = true
}

/**
 * Hands back whatever the test set ([result], read as any kind), says the file prints [printed],
 * and remembers the password it was given and how each read was asked for.
 */
internal class FakeStatementReader(var result: StatementRead = StatementRead.Failed(ImportProblem.Unreadable)) :
    StatementReader {
    override val pdfSupported = true
    var passwordSeen: String? = null
    var passwordAfter: CharArray? = null
    var printed = StatementAccount()
    var opens = 0
    val reads = mutableListOf<Pair<InstrumentType, String?>>()

    /** The currency each read was asked for. */
    val currencies = mutableListOf<Currency>()

    override suspend fun open(file: PickedFile, password: CharArray?): StatementOpen {
        opens++
        passwordSeen = password?.concatToString()
        passwordAfter = password
        val failed = result as? StatementRead.Failed
        if (failed != null && failed.problem in OPEN_PROBLEMS) return StatementOpen.Failed(failed.problem)
        return StatementOpen.Opened(
            object : OpenedStatement {
                override val printed = this@FakeStatementReader.printed

                override fun read(type: InstrumentType, last4: String?, currency: Currency): StatementRead {
                    reads += type to last4
                    currencies += currency
                    return result
                }
            },
        )
    }

    fun returns(statement: Statement) {
        result = StatementRead.Read(statement)
    }

    private companion object {
        /** Problems of opening the file rather than reading the statement in it. */
        val OPEN_PROBLEMS = setOf(
            ImportProblem.NeedsPassword,
            ImportProblem.WrongPassword,
            ImportProblem.Unreadable,
            ImportProblem.NoText,
            ImportProblem.PdfNotSupported,
            ImportProblem.TooLarge,
        )
    }
}

object TestFixtures {
    val root: File = System.getProperty("valo.fixtures.v1")?.let(::File)
        ?: generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "evals/fixtures/v1") }
            .first { it.isDirectory }

    val files = DirectoryFixtureFiles(root)
}
