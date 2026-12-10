package com.manikant.valo.domain.ledger.golden

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.StatementLine
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File

/**
 * Generator v1's monthly statements (`statements.json` and `statements/<instrument>/<month>.csv`):
 * one per bank account, credit card and BNPL account. The CSV is read here rather than through
 * `:capture:statements` (an Android module): the generator writes a plain six-column layout,
 * `Date,Narration,Ref No,Debit,Credit,Balance`, with OPENING and CLOSING BALANCE rows, rupees
 * with two decimals and one of five date styles. Card and BNPL statements print the amount owed.
 */
data class FixtureStatement(
    val id: String,
    val truthInstrumentId: String,
    val type: InstrumentType,
    val last4: String?,
    val issuerName: String,
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    /** As printed: held for accounts, owed for cards and BNPL. */
    val openingPrinted: Money,
    val closingPrinted: Money,
    val lines: List<FixtureStatementLine>,
) {
    val owed: Boolean get() = type == InstrumentType.CREDIT_CARD || type == InstrumentType.BNPL

    /**
     * The statement as the importer hands it to the ledger: balances held (owed is negative), and
     * [instrumentId] when the user picked the instrument (needed for BNPL, which has no number).
     */
    fun toStatement(instrumentId: String? = null): Statement {
        val sign = if (owed) -1 else 1
        return Statement(
            id = id,
            instrumentLast4 = last4,
            periodStart = periodStart,
            periodEnd = periodEnd,
            openingBalance = openingPrinted * sign,
            closingBalance = closingPrinted * sign,
            lines = lines.map { it.toLine(sign) },
            instrumentId = instrumentId,
        )
    }
}

/** One CSV row, with the truth transaction it prints. */
data class FixtureStatementLine(
    val id: String,
    val date: LocalDate,
    val narration: String,
    val refNo: String?,
    val amount: Money,
    val direction: Direction,
    val balancePrinted: Money,
    val truthId: String,
) {
    fun toLine(sign: Int) = StatementLine(
        id = id,
        date = date,
        description = narration,
        amount = amount,
        direction = direction,
        refNo = refNo,
        balanceAfter = balancePrinted * sign,
    )
}

object FixtureStatements {

    private val json = Json { ignoreUnknownKeys = true }

    private val MONTHS = Month.entries.associateBy { it.name.take(3).lowercase() }

    private const val CENTURY = 2000
    private const val COLUMNS = 6
    private const val PAISE_PER_RUPEE = 100

    /** The persona's statements, in file order; empty for fixtures without statements (v0). */
    fun load(persona: String, root: File): List<FixtureStatement> {
        val dir = File(root, persona)
        val index = File(dir, "statements.json").takeIf { it.isFile } ?: return emptyList()
        val statements = json.parseToJsonElement(index.readText()).jsonObject.getValue("statements").jsonArray
        return statements.map { statement(it.jsonObject, dir) }
    }

    private fun statement(o: JsonObject, dir: File): FixtureStatement {
        val id = o.string("id")
        val style = o.string("date_style")
        val ledgerIds = o.getValue("ledger_ids").jsonArray.map { it.jsonPrimitive.content }
        val rows = File(dir, o.string("file")).readLines().drop(1).filter { it.isNotBlank() }.map(::cells)
        val body = rows.filter { it[1] != "OPENING BALANCE" && it[1] != "CLOSING BALANCE" }
        check(body.size == ledgerIds.size) { "$id: ${body.size} lines for ${ledgerIds.size} ledger ids" }
        val lines = body.mapIndexed { i, row ->
            val debit = row[3].takeIf { it.isNotEmpty() }
            FixtureStatementLine(
                id = "$id#${i + 1}",
                date = date(row[0], style),
                narration = row[1],
                refNo = row[2].ifEmpty { null },
                amount = PersonaFixture.inr(paise(debit ?: row[4])),
                direction = if (debit != null) Direction.DEBIT else Direction.CREDIT,
                balancePrinted = PersonaFixture.inr(paise(row[5])),
                truthId = ledgerIds[i],
            )
        }
        val opening = PersonaFixture.inr(o.getValue("opening_balance_paise").jsonPrimitive.long)
        val closing = PersonaFixture.inr(o.getValue("closing_balance_paise").jsonPrimitive.long)
        check(PersonaFixture.inr(paise(rows.first()[5])) == opening) { "$id: opening row differs from the index" }
        return FixtureStatement(
            id = id,
            truthInstrumentId = o.string("instrument_id"),
            type = InstrumentType.valueOf(o.string("type")),
            last4 = o.getValue("last4").takeUnless { it is JsonNull }?.jsonPrimitive?.content,
            issuerName = o.string("issuer_name"),
            periodStart = LocalDate.parse(o.string("period_start")),
            periodEnd = LocalDate.parse(o.string("period_end")),
            openingPrinted = opening,
            closingPrinted = closing,
            lines = lines,
        )
    }

    /** The generator never quotes: narrations have no commas. */
    private fun cells(row: String): List<String> =
        row.split(',').map { it.trim() }.also { check(it.size == COLUMNS) { "unexpected row: $row" } }

    /** `"1240.00"` → 124000 paise, `"-56.70"` → -5670; exact, no floating point. */
    private fun paise(text: String): Long {
        val negative = text.startsWith('-')
        val (rupees, fraction) = text.removePrefix("-").split('.').let { it[0] to it.getOrElse(1) { "0" } }
        val magnitude = rupees.toLong() * PAISE_PER_RUPEE + fraction.padEnd(2, '0').take(2).toLong()
        return if (negative) -magnitude else magnitude
    }

    private fun date(text: String, style: String): LocalDate = when (style) {
        "yyyy-mm-dd" -> LocalDate.parse(text)

        "dd-mm-yyyy", "dd/mm/yyyy" -> text.split('-', '/').let {
            LocalDate(it[2].toInt(), it[1].toInt(), it[0].toInt())
        }

        "dd Mon yyyy", "dd-Mon-yy" -> text.split(' ', '-').let {
            val year = it[2].toInt().let { y -> if (y < 100) CENTURY + y else y }
            LocalDate(year, MONTHS.getValue(it[1].lowercase()), it[0].toInt())
        }

        else -> error("unknown date style $style")
    }

    private fun JsonObject.string(key: String): String = getValue(key).jsonPrimitive.content
}
