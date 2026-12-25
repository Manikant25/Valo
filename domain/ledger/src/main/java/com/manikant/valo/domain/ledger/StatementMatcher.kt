package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.StatementLine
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
 * A statement belongs to the instrument the user picked on import, else to the one with its
 * last-4 digits. A line matches a transaction on that instrument (or on a debit card it funds)
 * with the same direction and amount, dated within [LedgerConfig.statementDayTolerance] days and without a conflicting
 * reference, that no other line has matched. A spend abroad, captured in its own currency, is
 * billed on the statement in the card's: that line matches it when its narration prints the
 * amount the alert did ("USD 14.99"), and its amount is what the spend cost
 * ([Draft.billedAmount]). A shared reference wins, then the nearest date. A
 * statement that doesn't balance was read wrongly and is rejected whole. Each line's narration is
 * read for the payee and for kind words ([StatementNarration]).
 */
internal class StatementMatcher(private val registry: InstrumentRegistry, private val config: LedgerConfig) {

    /**
     * Adds the lines of [statements] to [drafts]; returns the ids of rejected statements. A line
     * two statements share (overlapping exports, or the CSV and the PDF of one month: line ids are
     * content hashes) is one movement, so it attaches once, from the first statement by id.
     */
    fun attach(statements: List<Statement>, drafts: MutableList<Draft>): List<String> {
        val rejected = mutableListOf<String>()
        val attached = HashSet<String>()
        // Numbers first: a statement the user put on an account another statement discovered finds it.
        val instruments = statements.sortedBy { it.instrumentId != null }.associate { it.id to instrumentOf(it) }
        statements.sortedBy { it.id }.forEach { statement ->
            val instrument = instruments[statement.id]
            if (!statement.balances || instrument == null) {
                rejected += statement.id
            } else {
                statement.lines.filter {
                    attached.add(it.id)
                }.sortedWith(compareBy({ it.date }, { it.id })).forEach { line ->
                    val observation = observe(line, InstrumentMatch(instrument.id, instrument.type))
                    val closest = compareBy<Draft>(
                        { !sameReference(it.refNo, line.refNo) },
                        { dayGap(it, line.date) },
                        { it.occurredAt },
                    )
                    val match = drafts.filter { fits(it, observation, line) }.minWithOrNull(closest)
                    if (match != null) match.add(observation) else drafts += Draft("t-${line.id}", observation)
                }
            }
        }
        return rejected
    }

    /**
     * The instrument the user picked on import, else the one with the statement's last-4 digits,
     * of the statement's type (a card statement never registers a bank account); `null` for an
     * instrument the user said isn't theirs.
     */
    private fun instrumentOf(statement: Statement): Instrument? = statement.instrumentId?.let(registry::instrument)
        ?: statement.instrumentLast4?.let { last4 ->
            val type = statement.instrumentType
            registry.numbered(last4, type ?: InstrumentType.BANK_ACCOUNT, typeStated = type != null)
        }?.takeUnless { registry.choices.isNotMine(it.id) }

    private fun fits(draft: Draft, observation: Observation, line: StatementLine): Boolean {
        val conflicting =
            draft.refNo != null && observation.refNo != null && !sameReference(draft.refNo, observation.refNo)
        return onStatement(draft, observation.instrument.instrumentId) && draft.direction == observation.direction &&
            sameAmount(draft, observation, line) && SourceType.STATEMENT !in draft.sourceTypes && !conflicting &&
            dayGap(draft, line.date) <= config.statementDayTolerance
    }

    /** The same amount, or a spend abroad billed in the statement's currency with its own amount printed. */
    private fun sameAmount(draft: Draft, observation: Observation, line: StatementLine): Boolean {
        val billedAbroad = draft.amount.currency != observation.amount.currency &&
            draft.amount in ForeignAmountText.printed(line.description)
        return draft.amount == observation.amount || billedAbroad
    }

    /** On the statement's instrument, or on a debit card it funds: the account statement prints card payments. */
    private fun onStatement(draft: Draft, statementInstrument: String?): Boolean {
        val id = draft.instrumentId ?: return false
        return id == statementInstrument || registry.instrument(id)?.fundedBy == statementInstrument
    }

    private fun dayGap(draft: Draft, date: LocalDate): Int =
        abs(draft.occurredAt.toLocalDateTime(config.zone).date.daysUntil(date))

    private fun observe(line: StatementLine, instrument: InstrumentMatch): Observation {
        val narration = StatementNarration.read(line.description, line.direction, registry.regions)
        return Observation(
            sourceType = SourceType.STATEMENT,
            rawRef = line.id,
            parsedBy = ParsedBy.STATEMENT,
            instrument = instrument,
            amount = line.amount,
            direction = line.direction,
            at = line.date.atTime(NOON, 0).toInstant(config.zone),
            refNo = line.refNo?.trim()?.ifEmpty { null },
            counterparties = narration.counterparties,
            balance = line.balanceAfter,
            confidence = 1f,
            kindHint = narration.kindHint,
        )
    }

    private companion object {
        /** A date-only line is placed at midday, so a time-zone shift never moves it to another day. */
        const val NOON = 12
    }
}
