package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.StoredInput
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.StatementLine
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.CapturedTransaction
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.time.Instant

/**
 * The ledger inputs a rebuild after a restart needs, to and from [StoredInput]: captured
 * notifications (kept [CapturedTransaction.withoutText], so never their text) and imported
 * statements. An input that can't be read back (a currency the app no longer knows) is skipped
 * rather than failing the rebuild.
 */
@Suppress("TooManyFunctions") // A writer and a reader for each shape stored: capture, statement, line, target, money.
internal object LedgerInputJson {

    const val NOTIFICATION = "notification"
    const val STATEMENT = "statement"

    /**
     * Marks a stored ledger that came from a generator persona, with which persona and options
     * ([PersonaChoice]), so a restart can read it again. An older marker without them (`{}`)
     * leaves the stored ledger as it is.
     */
    const val FIXTURE = "fixture"

    fun fixtureMarker(choice: PersonaChoice) = StoredInput(
        "fixture",
        FIXTURE,
        JsonObject(
            mapOf(
                "persona" to JsonPrimitive(choice.persona),
                "statements" to JsonPrimitive(choice.withStatements),
                "corrections" to JsonPrimitive(choice.withMerchantCorrections),
            ),
        ).toString(),
    )

    /** The persona a [FIXTURE] marker names, or `null` for an older marker or one that can't be read. */
    fun persona(marker: StoredInput): PersonaChoice? = read(marker) { obj ->
        PersonaChoice(
            persona = obj.getValue("persona").jsonPrimitive.content,
            withStatements = obj.getValue("statements").jsonPrimitive.boolean,
            withMerchantCorrections = obj.getValue("corrections").jsonPrimitive.boolean,
        )
    }

    private val json = Json

    class Decoded(val captures: List<CapturedTransaction>, val statements: List<PendingStatement>)

    fun encode(captures: List<CapturedTransaction>, statements: List<PendingStatement>): List<StoredInput> =
        captures.map { StoredInput(it.message.id, NOTIFICATION, capture(it.withoutText()).toString()) } +
            statements.map { StoredInput("statement:${it.statement.id}", STATEMENT, statement(it).toString()) }

    fun decode(inputs: List<StoredInput>): Decoded = Decoded(
        captures = inputs.filter { it.kind == NOTIFICATION }.mapNotNull { read(it) { obj -> capture(obj) } },
        statements = inputs.filter { it.kind == STATEMENT }.mapNotNull { read(it) { obj -> statement(obj) } },
    )

    private inline fun <T> read(input: StoredInput, block: (JsonObject) -> T): T? =
        runCatching { block(json.parseToJsonElement(input.body).jsonObject) }.getOrNull()

    private fun capture(captured: CapturedTransaction): JsonObject {
        val message = captured.message
        val extraction = captured.extraction
        return JsonObject(
            mapOf(
                "id" to JsonPrimitive(message.id),
                "source" to JsonPrimitive(message.sourceType.name),
                "sender" to JsonPrimitive(message.sender),
                "instrument_text" to JsonPrimitive(message.body),
                "received_at" to JsonPrimitive(message.receivedAt.toEpochMilliseconds()),
                "kind" to JsonPrimitive(extraction.kind.name),
                "amount" to money(extraction.amount),
                "direction" to JsonPrimitive(extraction.direction.name),
                "account_last4" to JsonPrimitive(extraction.accountLast4),
                "merchant" to JsonPrimitive(extraction.merchant),
                "ref_no" to JsonPrimitive(extraction.refNo),
                "balance" to (extraction.balance?.let(::money) ?: JsonNull),
                "date" to JsonPrimitive(extraction.date?.toString()),
                "parsed_by" to JsonPrimitive(extraction.parsedBy.name),
                "confidence" to JsonPrimitive(extraction.confidence),
            ),
        )
    }

    private fun capture(o: JsonObject): CapturedTransaction {
        val id = o.text("id")!!
        val message = RawMessage(
            id = id,
            sourceType = SourceType.valueOf(o.text("source")!!),
            sender = o.text("sender")!!,
            body = o.text("instrument_text")!!,
            receivedAt = Instant.fromEpochMilliseconds(o.getValue("received_at").jsonPrimitive.long),
        )
        val extraction = ExtractedTransaction(
            rawMessageId = id,
            kind = TxnKind.valueOf(o.text("kind")!!),
            amount = money(o.getValue("amount"))!!,
            direction = Direction.valueOf(o.text("direction")!!),
            accountLast4 = o.text("account_last4"),
            merchant = o.text("merchant"),
            refNo = o.text("ref_no"),
            balance = money(o["balance"]),
            date = o.text("date")?.let(LocalDate::parse),
            parsedBy = ParsedBy.valueOf(o.text("parsed_by")!!),
            confidence = o.getValue("confidence").jsonPrimitive.float,
        )
        return CapturedTransaction(message, extraction)
    }

    private fun statement(pending: PendingStatement): JsonObject {
        val statement = pending.statement
        return JsonObject(
            mapOf(
                "name" to JsonPrimitive(pending.name),
                "target" to target(pending.target),
                "id" to JsonPrimitive(statement.id),
                "last4" to JsonPrimitive(statement.instrumentLast4),
                "instrument_id" to JsonPrimitive(statement.instrumentId),
                "period_start" to JsonPrimitive(statement.periodStart.toString()),
                "period_end" to JsonPrimitive(statement.periodEnd.toString()),
                "opening" to money(statement.openingBalance),
                "closing" to money(statement.closingBalance),
                "lines" to JsonArray(statement.lines.map(::line)),
            ),
        )
    }

    private fun statement(o: JsonObject): PendingStatement = PendingStatement(
        name = o.text("name")!!,
        target = target(o.getValue("target").jsonObject),
        statement = Statement(
            id = o.text("id")!!,
            instrumentLast4 = o.text("last4"),
            periodStart = LocalDate.parse(o.text("period_start")!!),
            periodEnd = LocalDate.parse(o.text("period_end")!!),
            openingBalance = money(o.getValue("opening"))!!,
            closingBalance = money(o.getValue("closing"))!!,
            lines = o.getValue("lines").jsonArray.map { line(it.jsonObject) },
            instrumentId = o.text("instrument_id"),
        ),
    )

    private fun line(line: StatementLine) = JsonObject(
        mapOf(
            "id" to JsonPrimitive(line.id),
            "date" to JsonPrimitive(line.date.toString()),
            "description" to JsonPrimitive(line.description),
            "amount" to money(line.amount),
            "direction" to JsonPrimitive(line.direction.name),
            "ref_no" to JsonPrimitive(line.refNo),
            "balance_after" to (line.balanceAfter?.let(::money) ?: JsonNull),
        ),
    )

    private fun line(o: JsonObject) = StatementLine(
        id = o.text("id")!!,
        date = LocalDate.parse(o.text("date")!!),
        description = o.text("description")!!,
        amount = money(o.getValue("amount"))!!,
        direction = Direction.valueOf(o.text("direction")!!),
        refNo = o.text("ref_no"),
        balanceAfter = money(o["balance_after"]),
    )

    private fun target(target: StatementTarget): JsonObject = JsonObject(
        when (target) {
            is StatementTarget.Existing -> mapOf(
                "as" to JsonPrimitive("existing"),
                "id" to JsonPrimitive(target.instrumentId),
            )

            is StatementTarget.ByNumber -> mapOf(
                "as" to JsonPrimitive("number"),
                "last4" to JsonPrimitive(target.last4),
            )

            // Imports save an added account as a choice and store it as Existing; by its number otherwise.
            is StatementTarget.Added -> mapOf(
                "as" to JsonPrimitive("number"),
                "last4" to JsonPrimitive(target.last4),
            )

            is StatementTarget.New -> mapOf("as" to JsonPrimitive("new"), "issuer" to JsonPrimitive(target.issuer))
        } + ("type" to JsonPrimitive(target.type.name)),
    )

    private fun target(o: JsonObject): StatementTarget {
        val type = InstrumentType.valueOf(o.text("type")!!)
        return when (o.text("as")) {
            "existing" -> StatementTarget.Existing(o.text("id")!!, type)
            "new" -> StatementTarget.New(type, o.text("issuer")!!)
            else -> StatementTarget.ByNumber(type, o.text("last4"))
        }
    }

    private fun money(money: Money) =
        JsonObject(mapOf("minor" to JsonPrimitive(money.minor), "currency" to JsonPrimitive(money.currency.code)))

    private fun money(element: JsonElement?): Money? {
        val o = (element as? JsonObject) ?: return null
        val currency = Currency.forCode(o.text("currency")!!) ?: error("unknown currency")
        return Money(o.getValue("minor").jsonPrimitive.long, currency)
    }

    private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
}

/** A generator persona and the options it was loaded with. */
internal data class PersonaChoice(
    val persona: String,
    val withStatements: Boolean,
    val withMerchantCorrections: Boolean,
)
