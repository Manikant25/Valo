package com.manikant.valo.core.data.portability

import java.io.Writer

/**
 * RFC 4180 CSV (comma, CRLF, double quotes) for the spreadsheet export (D-04), with formula
 * injection guarded: merchant names and notes come from messages anyone can send, so a [text]
 * cell starting with `=`, `+`, `-`, `@`, a tab or a carriage return gets a leading `'`, and
 * Excel, Google Sheets or LibreOffice show it as text instead of running it. Numbers the export
 * produces itself go through [number] and are never prefixed. Plain Kotlin, so it can move to
 * `commonMain` (S7).
 */
internal class CsvWriter(private val out: Writer) {

    /** A cell to write: text from data (guarded), or a number the export formatted itself. */
    sealed interface Cell

    @JvmInline
    value class Text(val value: String) : Cell

    @JvmInline
    value class Number(val value: String) : Cell

    fun row(cells: List<Cell>) {
        cells.forEachIndexed { index, cell ->
            if (index > 0) out.write(','.code)
            out.write(
                when (cell) {
                    is Text -> quote(neutralise(cell.value))
                    is Number -> cell.value
                },
            )
        }
        out.write("\r\n")
    }

    fun row(vararg cells: Cell) = row(cells.asList())

    /** Excel reads a file as UTF-8 only with this mark; other tools ignore it. */
    fun byteOrderMark() = out.write('\uFEFF'.code)

    companion object {
        private val FORMULA_STARTS = setOf('=', '+', '-', '@', '\t', '\r')
        private val NEEDS_QUOTES = setOf(',', '"', '\n', '\r')

        fun neutralise(value: String): String = if (value.isNotEmpty() &&
            value[0] in FORMULA_STARTS
        ) {
            "'$value"
        } else {
            value
        }

        fun quote(value: String): String = if (value.any { it in NEEDS_QUOTES }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
    }
}

internal fun text(value: String?): CsvWriter.Cell = CsvWriter.Text(value.orEmpty())

internal fun number(value: String): CsvWriter.Cell = CsvWriter.Number(value)
