package com.manikant.valo.capture.statements.pdf

import com.manikant.valo.capture.statements.BalanceSemantics
import com.manikant.valo.capture.statements.table.BalanceLabels
import com.manikant.valo.capture.statements.table.PrintedBalances
import com.manikant.valo.capture.statements.table.normalizeLabel
import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate

/** The transaction rows and printed balances of a PDF statement's text. */
internal class PdfTable(val rows: List<PdfRowBuilder>, val printed: PrintedBalances)

/**
 * Walks the lines of a PDF statement's text and groups them into rows:
 *
 * - **Rows** start with a date (and maybe a value date) and end with up to [PdfTableLayout.maxAmounts]
 *   amounts. When the amounts come on a later line (drawing-order text), the lines between are
 *   the wrapped narration.
 * - **Wrapped narrations:** up to [MAX_WRAPPED_LINES] lines without data under a row on the same
 *   page, unless they are page furniture (page numbers, disclaimers, repeated page headers).
 * - **Balances:** dated balance rows (`01-01-2026 OPENING BALANCE 64,300.00`) and labelled
 *   balances anywhere (`Opening Balance: 64,300.00`, `Balance C/F 1,200.00 Cr`).
 * - **Header lines** are skipped wherever they repeat.
 */
internal class PdfTableReader(
    private val layout: PdfTableLayout,
    private val reader: PdfLineReader,
    private val semantics: BalanceSemantics,
    private val isFurniture: (TextLine) -> Boolean,
) {
    private val rows = mutableListOf<PdfRowBuilder>()
    private val balances = BalanceCollector()
    private var period: Pair<LocalDate, LocalDate>? = null
    private var open: PdfRowBuilder? = null
    private var inTable = false

    fun read(lines: List<TextLine>): PdfTable {
        lines.forEach(::accept)
        close()
        return PdfTable(rows.toList(), balances.printed(period))
    }

    private fun accept(line: TextLine) {
        val text = line.text
        if (period == null) period = reader.period(text)
        if (text in layout.headerLines) {
            inTable = true
            close()
            return
        }
        val row = reader.row(text, layout.maxAmounts)
        val rowStart = if (row == null && inTable) reader.rowStart(text) else null
        val current = open
        when {
            row != null -> startRow(line, row.date, row.middle, AmountTail("", row.amounts))
            rowStart != null -> startRow(line, rowStart.first, rowStart.second, amounts = null)
            labelled(text) -> close()
            current != null && !current.complete && current.page == line.page -> continueRow(current, line)
            current != null && canWrap(current, line) -> current.wrap(text)
            else -> close()
        }
    }

    /** A line of an incomplete row: its amounts, or more of its narration. */
    private fun continueRow(current: PdfRowBuilder, line: TextLine) {
        val tail = reader.tail(line.text, layout.maxAmounts)
        when {
            tail != null -> current.finish(tail)
            canWrap(current, line) -> current.wrap(line.text)
            else -> close()
        }
    }

    private fun startRow(line: TextLine, date: LocalDate, middle: String, amounts: AmountTail?) {
        close()
        inTable = true
        if (amounts != null && balanceRow(date, middle, amounts)) return
        open = PdfRowBuilder(rows.size + 1, line.page, date, middle).also { builder ->
            amounts?.let(builder::finish)
            rows += builder
        }
    }

    /** A dated `OPENING BALANCE` or `CLOSING BALANCE` row: a printed balance, not a line. */
    private fun balanceRow(date: LocalDate, middle: String, amounts: AmountTail): Boolean {
        val kind = BalanceLabels.kind(middle) ?: return false
        amounts.amounts.lastOrNull {
            it != null
        }?.let { balances.add(kind, normalizeLabel(middle), it.heldBalance(semantics), date) }
        return true
    }

    /** Records the labelled balances on a line; whether there were any. */
    private fun labelled(text: String): Boolean {
        val found = reader.labelledBalances(text)
        found.forEach { balances.add(it.kind, it.label, it.amount.heldBalance(semantics), date = null) }
        return found.isNotEmpty()
    }

    private fun canWrap(row: PdfRowBuilder, line: TextLine): Boolean = row.page == line.page &&
        row.wrappedLines < MAX_WRAPPED_LINES && !reader.hasData(line.text) && !isFurniture(line)

    /** Ends the open row; one whose amounts never came wasn't a row (a date in a page header, say). */
    private fun close() {
        open?.takeUnless { it.complete }?.let(rows::remove)
        open = null
    }

    /**
     * The first opening and the last closing balance. Statement-level labels win over page-wise
     * carry-forwards, which a multi-page statement repeats on every page.
     */
    private class BalanceCollector {
        private class Found(val amount: Money, val date: LocalDate?)

        private var opening: Found? = null
        private var openingCarry: Found? = null
        private var closing: Found? = null
        private var closingCarry: Found? = null

        fun add(kind: BalanceLabels.Kind, label: String, held: Money, date: LocalDate?) {
            val found = Found(held, date)
            val carry = BalanceLabels.isCarry(label)
            when {
                kind == BalanceLabels.Kind.CLOSING && carry -> closingCarry = found
                kind == BalanceLabels.Kind.CLOSING -> closing = found
                carry -> openingCarry = openingCarry ?: found
                else -> opening = opening ?: found
            }
        }

        fun printed(period: Pair<LocalDate, LocalDate>?): PrintedBalances {
            val opening = opening ?: openingCarry
            val closing = closing ?: closingCarry
            return PrintedBalances(
                opening = opening?.amount,
                closing = closing?.amount,
                openingDate = period?.first ?: opening?.date,
                closingDate = period?.second ?: closing?.date,
            )
        }
    }

    private companion object {
        const val MAX_WRAPPED_LINES = 3
    }
}
