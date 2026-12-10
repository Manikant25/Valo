package com.manikant.valo.core.data

import com.manikant.valo.core.data.fixture.DirectoryFixtureFiles
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.data.statement.StatementRead
import com.manikant.valo.core.data.statement.StatementReader
import com.manikant.valo.core.database.LedgerStore
import com.manikant.valo.core.database.StoredLedger
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.TransactionSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asFlow
import java.io.File
import kotlin.time.Instant

/** The database, in memory. */
class FakeLedgerStore : LedgerStore {
    var ledger = StoredLedger.EMPTY
    val templates = linkedMapOf<String, LearnedTemplate>()
    var storedRules = emptyList<Rule>()
    var clears = 0

    override suspend fun replaceLedger(ledger: StoredLedger) {
        this.ledger = ledger
    }

    override suspend fun loadLedger() = ledger

    override suspend fun learnedTemplates() = templates.values.toList()

    override suspend fun saveLearnedTemplate(template: LearnedTemplate) {
        templates[template.id] = template
    }

    override suspend fun rules() = storedRules

    override suspend fun replaceRules(rules: List<Rule>) {
        storedRules = rules
    }

    override suspend fun clearAll() {
        clears++
        ledger = StoredLedger.EMPTY
        templates.clear()
        storedRules = emptyList()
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

/** Hands back whatever the test set, and remembers the password it was given. */
internal class FakeStatementReader(var result: StatementRead = StatementRead.Failed(ImportProblem.Unreadable)) :
    StatementReader {
    override val pdfSupported = true
    var passwordSeen: String? = null
    var passwordAfter: CharArray? = null

    override suspend fun read(file: PickedFile, password: CharArray?, target: StatementTarget): StatementRead {
        passwordSeen = password?.concatToString()
        passwordAfter = password
        return result
    }

    fun returns(statement: Statement) {
        result = StatementRead.Read(statement)
    }
}

object TestFixtures {
    val root: File = System.getProperty("valo.fixtures.v1")?.let(::File)
        ?: generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "evals/fixtures/v1") }
            .first { it.isDirectory }

    val files = DirectoryFixtureFiles(root)
}
