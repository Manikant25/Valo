package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.StatementLine
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs

/**
 * Matches statement lines to captured transactions, and turns the lines nothing captured into
 * transactions of their own (the statement is the backbone; messages are the live feed).
 *
 * A line matches a transaction on the statement's instrument with the same direction and amount,
 * dated within [LedgerConfig.statementDayTolerance] days and without a conflicting reference,
 * that no other line has matched. A shared reference wins, then the nearest date. A statement
 * that doesn't balance was read wrongly and is rejected whole.
 */
internal class StatementMatcher(private val registry: InstrumentRegistry, private val config: LedgerConfig) {

    /** Adds the lines of [statements] to [drafts]; returns the ids of rejected statements. */
    fun attach(statements: List<Statement>, drafts: MutableList<Draft>): List<String> {
        val rejected = mutableListOf<String>()
        statements.sortedBy { it.id }.forEach { statement ->
            val last4 = statement.instrumentLast4
            if (!statement.balances || last4 == null) {
                rejected += statement.id
            } else {
                val instrument = registry.numbered(last4, InstrumentType.BANK_ACCOUNT)
                statement.lines.sortedWith(compareBy({ it.date }, { it.id })).forEach { line ->
                    val observation = observe(line, InstrumentMatch(instrument.id, instrument.type))
                    val closest = compareBy<Draft>(
                        { !sameReference(it.refNo, line.refNo) },
                        { dayGap(it, line.date) },
                        { it.occurredAt },
                    )
                    val match = drafts.filter { fits(it, observation, line.date) }.minWithOrNull(closest)
                    if (match != null) match.add(observation) else drafts += Draft("t-${line.id}", observation)
                }
            }
        }
        return rejected
    }

    private fun fits(draft: Draft, observation: Observation, date: LocalDate): Boolean {
        val conflicting =
            draft.refNo != null && observation.refNo != null && !sameReference(draft.refNo, observation.refNo)
        return draft.instrumentId == observation.instrument.instrumentId && draft.direction == observation.direction &&
            draft.amount == observation.amount && SourceType.STATEMENT !in draft.sourceTypes && !conflicting &&
            dayGap(draft, date) <= config.statementDayTolerance
    }

    private fun dayGap(draft: Draft, date: LocalDate): Int =
        abs(draft.occurredAt.toLocalDateTime(config.zone).date.daysUntil(date))

    private fun observe(line: StatementLine, instrument: InstrumentMatch) = Observation(
        sourceType = SourceType.STATEMENT,
        rawRef = line.id,
        parsedBy = ParsedBy.STATEMENT,
        instrument = instrument,
        amount = line.amount,
        direction = line.direction,
        at = line.date.atTime(NOON, 0).toInstant(config.zone),
        refNo = line.refNo?.trim()?.ifEmpty { null },
        counterparty = line.description.trim().ifEmpty { null },
        balance = line.balanceAfter,
        confidence = 1f,
        kindHint = if (line.direction == Direction.DEBIT) TxnKind.PURCHASE else TxnKind.INCOME,
    )

    private companion object {
        /** A date-only line is placed at midday, so a time-zone shift never moves it to another day. */
        const val NOON = 12
    }
}
