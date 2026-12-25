package com.manikant.valo.core.data.statement

import android.net.Uri
import com.manikant.valo.capture.statements.BalanceSemantics
import com.manikant.valo.capture.statements.PdfStatementImporter
import com.manikant.valo.capture.statements.StatementFile
import com.manikant.valo.capture.statements.StatementFileRead
import com.manikant.valo.capture.statements.StatementImportOptions
import com.manikant.valo.capture.statements.StatementImportResult
import com.manikant.valo.capture.statements.StatementImporter
import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementAccount
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Statement

/** Opens a picked statement file, says which account it prints, and reads it into a [Statement]. */
internal interface StatementReader {

    val pdfSupported: Boolean

    /** Reads the file into memory; [password] opens a locked PDF and is only read during the call. */
    suspend fun open(file: PickedFile, password: CharArray?): StatementOpen
}

internal sealed interface StatementOpen {
    class Opened(val statement: OpenedStatement) : StatementOpen

    class Failed(val problem: ImportProblem) : StatementOpen
}

/** A statement file in memory: read it as often as needed, as an account's or a card's. */
internal interface OpenedStatement {

    /** The account or card the file prints. */
    val printed: StatementAccount

    /**
     * The statement, read as a [type]'s (cards' balances are owed) with its amounts in [currency]
     * (the account's, else the home currency: never a fixed one); [last4] goes into its line ids.
     */
    fun read(type: InstrumentType, last4: String?, currency: Currency): StatementRead
}

internal sealed interface StatementRead {
    class Read(val statement: Statement) : StatementRead

    class Failed(val problem: ImportProblem) : StatementRead
}

/** [StatementReader] over the CSV and PDF importers of `:capture:statements`. */
internal class ImporterStatementReader(private val csv: StatementImporter, private val pdf: PdfStatementImporter) :
    StatementReader {

    override val pdfSupported: Boolean get() = pdf.isSupported

    override suspend fun open(file: PickedFile, password: CharArray?): StatementOpen {
        val uri = Uri.parse(file.uri)
        return when (val opened = if (file.isPdf) pdf.open(uri, password) else csv.openCsv(uri)) {
            is StatementFileRead.Opened -> StatementOpen.Opened(FileStatement(opened.file))
            is StatementFileRead.Failed -> StatementOpen.Failed(opened.problem.toImportProblem())
        }
    }

    private class FileStatement(private val file: StatementFile) : OpenedStatement {
        override val printed = StatementAccount(file.printed.last4, file.printed.type)

        override fun read(type: InstrumentType, last4: String?, currency: Currency): StatementRead {
            val options = StatementImportOptions(
                instrumentLast4 = last4,
                currency = currency,
                balanceSemantics = BalanceSemantics.of(type),
            )
            return when (val result = file.parse(options)) {
                is StatementImportResult.Imported -> StatementRead.Read(result.statement)
                is StatementImportResult.Rejected -> StatementRead.Failed(result.problem.toImportProblem())
            }
        }
    }
}

@Suppress("CyclomaticComplexMethod") // One branch per problem.
internal fun StatementProblem.toImportProblem(): ImportProblem = when (this) {
    StatementProblem.NeedsPassword -> ImportProblem.NeedsPassword
    StatementProblem.WrongPassword -> ImportProblem.WrongPassword
    StatementProblem.NoText -> ImportProblem.NoText
    StatementProblem.PdfNotSupported -> ImportProblem.PdfNotSupported
    StatementProblem.UnsupportedLayout -> ImportProblem.UnsupportedLayout
    StatementProblem.Unreadable -> ImportProblem.Unreadable
    StatementProblem.NoTransactions -> ImportProblem.NoTransactions
    StatementProblem.BalancesUnknown -> ImportProblem.BalancesUnknown
    is StatementProblem.TooLarge -> ImportProblem.TooLarge
    is StatementProblem.DoesNotBalance -> ImportProblem.DoesNotBalance(expectedClosing, closing)
    is StatementProblem.RunningBalanceBroken -> ImportProblem.RunningBalanceBroken(row)
    is StatementProblem.HeaderNotFound -> ImportProblem.NoHeader
    is StatementProblem.BadDate -> ImportProblem.BadDate(row, text)
    is StatementProblem.BadAmount -> ImportProblem.BadAmount(row, column, text)
    is StatementProblem.AmbiguousAmount -> ImportProblem.AmbiguousAmount(row)
    is StatementProblem.BadIndicator -> ImportProblem.BadIndicator(row, text)
    is StatementProblem.RowAfterTable -> ImportProblem.RowAfterTable(row)
    is StatementProblem.CutShort -> ImportProblem.CutShort(row)
    is StatementProblem.Unchecked -> ImportProblem.Unchecked(row)
}
