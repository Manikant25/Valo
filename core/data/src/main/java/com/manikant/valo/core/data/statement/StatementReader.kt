package com.manikant.valo.core.data.statement

import android.net.Uri
import com.manikant.valo.capture.statements.BalanceSemantics
import com.manikant.valo.capture.statements.PdfStatementImporter
import com.manikant.valo.capture.statements.StatementImportOptions
import com.manikant.valo.capture.statements.StatementImportResult
import com.manikant.valo.capture.statements.StatementImporter
import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.model.Statement

/** Reads a picked statement file into a [Statement], or says why it can't. */
internal interface StatementReader {

    val pdfSupported: Boolean

    suspend fun read(file: PickedFile, password: CharArray?, target: StatementTarget): StatementRead
}

internal sealed interface StatementRead {
    class Read(val statement: Statement) : StatementRead

    class Failed(val problem: ImportProblem) : StatementRead
}

/** [StatementReader] over the CSV and PDF importers of `:capture:statements`. */
internal class ImporterStatementReader(private val csv: StatementImporter, private val pdf: PdfStatementImporter) :
    StatementReader {

    override val pdfSupported: Boolean get() = pdf.isSupported

    override suspend fun read(file: PickedFile, password: CharArray?, target: StatementTarget): StatementRead {
        val options = StatementImportOptions(
            instrumentLast4 = (target as? StatementTarget.ByNumber)?.last4,
            balanceSemantics = BalanceSemantics.of(target.type),
        )
        val uri = Uri.parse(file.uri)
        val result = if (file.isPdf) pdf.import(uri, password, options) else csv.importCsv(uri, options = options)
        return when (result) {
            is StatementImportResult.Imported -> StatementRead.Read(result.statement)
            is StatementImportResult.Rejected -> StatementRead.Failed(result.problem.toImportProblem())
        }
    }
}

internal fun StatementProblem.toImportProblem(): ImportProblem = when (this) {
    StatementProblem.NeedsPassword -> ImportProblem.NeedsPassword
    StatementProblem.WrongPassword -> ImportProblem.WrongPassword
    StatementProblem.NoText -> ImportProblem.NoText
    StatementProblem.PdfNotSupported -> ImportProblem.PdfNotSupported
    StatementProblem.UnsupportedLayout -> ImportProblem.UnsupportedLayout
    StatementProblem.Unreadable -> ImportProblem.Unreadable
    is StatementProblem.TooLarge -> ImportProblem.TooLarge
    is StatementProblem.DoesNotBalance -> ImportProblem.DoesNotBalance(expectedClosing, closing)
    is StatementProblem.RunningBalanceBroken -> ImportProblem.RunningBalanceBroken(row)
    else -> ImportProblem.Other(toString())
}
