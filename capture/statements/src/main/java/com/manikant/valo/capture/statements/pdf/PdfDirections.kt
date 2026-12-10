package com.manikant.valo.capture.statements.pdf

import com.manikant.valo.capture.statements.BalanceSemantics
import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.capture.statements.table.StatementRow
import com.manikant.valo.capture.statements.table.reject
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import kotlinx.datetime.LocalDate

/** A transaction row read from PDF text whose direction may still be unknown. */
internal class PdfRow(
    val number: Int,
    val date: LocalDate,
    val description: String,
    val refNo: String?,
    /** Never negative. */
    val amount: Money,
    /** From a `Dr`/`Cr` marker, a sign, or a filled debit or credit column; `null` when the text doesn't say. */
    val explicit: Direction?,
    /** As money held. */
    val balance: Money?,
)

/**
 * Decides each row's direction. Extracted text loses column positions, so a lone amount in a
 * debit/credit table doesn't say which column it was in; the running balance does: a held
 * balance that rises by the amount is a credit, one that falls is a debit. Rows are walked oldest
 * first from the opening balance, trying the printed order and then the reverse.
 */
internal object PdfDirections {

    fun resolve(rows: List<PdfRow>, opening: Money?, semantics: BalanceSemantics): List<StatementRow> {
        val forward = walk(rows, opening, semantics)
        if (forward is Walk.Done) return forward.rows
        val backward = walk(rows.reversed(), opening, semantics)
        if (backward is Walk.Done) return backward.rows.reversed()
        reject((forward as Walk.Failed).problem)
    }

    private sealed interface Walk {
        class Done(val rows: List<StatementRow>) : Walk
        class Failed(val problem: StatementProblem) : Walk
    }

    private fun walk(rows: List<PdfRow>, opening: Money?, semantics: BalanceSemantics): Walk {
        var previous = opening
        val resolved = rows.map { row ->
            val direction = when (val decided = direction(row, previous, semantics)) {
                is Decision.Known -> decided.direction
                is Decision.Unknown -> return Walk.Failed(decided.problem)
            }
            val signed = if (direction == Direction.DEBIT) -row.amount else row.amount
            previous = row.balance ?: previous?.plus(signed)
            StatementRow(row.number, row.date, row.description, row.amount, direction, row.refNo, row.balance)
        }
        return Walk.Done(resolved)
    }

    private sealed interface Decision {
        class Known(val direction: Direction) : Decision
        class Unknown(val problem: StatementProblem) : Decision
    }

    private fun direction(row: PdfRow, previous: Money?, semantics: BalanceSemantics): Decision = when {
        row.balance != null && previous != null -> byBalance(row, row.balance - previous)

        row.explicit != null -> Decision.Known(row.explicit)

        // A running balance with nothing before it: the first row of a file without an opening balance.
        row.balance != null -> Decision.Unknown(StatementProblem.BalancesUnknown)

        // Card statements print spends plain and mark payments and refunds (`Cr`, or a minus).
        semantics == BalanceSemantics.OWED -> Decision.Known(Direction.DEBIT)

        else -> Decision.Unknown(StatementProblem.AmbiguousAmount(row.number))
    }

    private fun byBalance(row: PdfRow, change: Money): Decision {
        val broken = Decision.Unknown(StatementProblem.RunningBalanceBroken(row.number))
        val implied = when (change) {
            row.amount -> Direction.CREDIT
            -row.amount -> Direction.DEBIT
            else -> return broken
        }
        val conflicts = row.explicit != null && row.explicit != implied && !row.amount.isZero
        return if (conflicts) broken else Decision.Known(row.explicit ?: implied)
    }
}
