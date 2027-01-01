package com.manikant.valo.domain.ingest.fixtures

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import kotlin.time.Instant

/** What the generator says a message is: its fields as a perfect extractor would read them. */
data class Truth(
    val isTxn: Boolean,
    val kind: TxnKind?,
    val amount: Money?,
    val direction: Direction?,
    val accountLast4: String?,
    val merchant: String?,
    val refNo: String?,
    val balance: Money?,
    val date: LocalDate?,
)

/** One message of a synthetic inbox (`evals/fixtures/.../messages.jsonl` or the S1 extraction set). */
data class FixtureMessage(
    val id: String,
    val formatId: String,
    /**
     * The generator's class: transaction, otp, promo, statement, reminder, mandate, balance_info,
     * collect_request or scam.
     */
    val fixtureClass: String,
    val raw: RawMessage,
    val ledgerIds: List<String>,
    val truth: Truth,
) {
    /** The [MessageClass] the fixture class stands for; a due or bill reminder counts as statement-generated. */
    val expectedClass: MessageClass get() = CLASSES.getValue(fixtureClass)

    /** The truth as an extraction, as a user confirming the message would enter it. */
    fun truthExtraction(parsedBy: ParsedBy = ParsedBy.USER): ExtractedTransaction = ExtractedTransaction(
        rawMessageId = raw.id,
        kind = truth.kind!!,
        amount = truth.amount!!,
        direction = truth.direction!!,
        accountLast4 = truth.accountLast4,
        merchant = truth.merchant,
        refNo = truth.refNo,
        balance = truth.balance,
        date = truth.date,
        parsedBy = parsedBy,
        confidence = 1f,
    )

    companion object {
        val CLASSES = mapOf(
            "transaction" to MessageClass.TRANSACTION,
            "otp" to MessageClass.OTP,
            "promo" to MessageClass.PROMO,
            "statement" to MessageClass.STATEMENT_GENERATED,
            "reminder" to MessageClass.STATEMENT_GENERATED,
            "mandate" to MessageClass.MANDATE,
            "balance_info" to MessageClass.BALANCE_INFO,
            "collect_request" to MessageClass.COLLECT_REQUEST,
            "scam" to MessageClass.SCAM,
        )
    }
}

/** A truth transaction of a persona's ledger (only what the end-to-end comparison needs). */
data class TruthTransaction(
    val id: String,
    val instrumentId: String,
    /** The card a debit-card payment went through; [instrumentId] is the account it debited. */
    val via: String?,
    val kind: TxnKind,
    val direction: Direction,
    val amount: Money,
)

data class Persona(
    val name: String,
    val messages: List<FixtureMessage>,
    val transactions: List<TruthTransaction>,
    /** Truth instrument id → last 4 digits, where it has them. */
    val instrumentLast4: Map<String, String?>,
)

object Fixtures {
    val PERSONAS = listOf("salaried", "freelancer", "student", "family")

    /**
     * Generator v1 only: spends euros and dollars on a rupee card. Its ledger amounts are the rupee
     * bills while a spend-abroad alert prints the foreign amount, so the end-to-end comparisons
     * over [PERSONAS] leave it out; the template checks read its messages.
     */
    const val TRAVELLER = "traveller"

    /**
     * Generator v1 only (#294): moves money to an own account at a bank Valo doesn't read, and into
     * funds. Kinds only the ledger can tell; the template checks read its messages.
     */
    const val INVESTOR = "investor"

    private val json = Json { ignoreUnknownKeys = true }

    /** `evals/fixtures`: the Gradle-provided `valo.fixtures` property, or found walking up from here. */
    val root: File by lazy {
        System.getProperty("valo.fixtures")?.let(::File)
            ?: generateSequence(File("").absoluteFile) { it.parentFile }
                .map { File(it, "evals/fixtures") }
                .first { it.isDirectory }
    }

    /** Generator v0 (`null`, 90 days) or v1 (`"v1"`, 12 months). */
    fun persona(name: String, version: String?): Persona {
        val dir = if (version == null) File(root, name) else File(File(root, version), name)
        val ledger = json.parseToJsonElement(File(dir, "ledger.json").readText()).jsonObject
        return Persona(
            name = name,
            messages = readMessages(File(dir, "messages.jsonl")),
            transactions = ledger.array("transactions").map {
                TruthTransaction(
                    id = it.string("id")!!,
                    instrumentId = it.string("instrument_id")!!,
                    via = it.string("via_instrument_id"),
                    kind = TxnKind.valueOf(it.string("kind")!!),
                    direction = Direction.valueOf(it.string("direction")!!),
                    amount = inr(it.long("amount_paise")!!),
                )
            },
            instrumentLast4 = ledger.array("instruments").associate { it.string("id")!! to it.string("last4") },
        )
    }

    /** The S1 extraction set: seen and held-out formats, including those reserved from every persona fixture. */
    fun extractionSet(): List<FixtureMessage> = readMessages(File(root, "extraction/extraction_set.jsonl"))

    /** Formats generator v1 keeps out of every persona fixture (`evals/fixtures/v1/manifest.json`). */
    fun reservedFormats(): Set<String> {
        val manifest = json.parseToJsonElement(File(root, "v1/manifest.json").readText()).jsonObject
        return manifest.getValue("reserved_formats").jsonArray.map { it.jsonPrimitive.content }.toSet()
    }

    fun inr(paise: Long) = Money(paise, Currency.INR)

    /** A message's amount is in rupees unless its truth names a `currency` (a spend abroad). */
    private fun currencyOf(truth: JsonObject): Currency = truth.string("currency")?.let(Currency::of) ?: Currency.INR

    private fun readMessages(file: File): List<FixtureMessage> =
        file.readLines().filter { it.isNotBlank() }.map { message(json.parseToJsonElement(it).jsonObject) }

    private fun message(o: JsonObject): FixtureMessage {
        val truth = o.getValue("truth").jsonObject
        return FixtureMessage(
            id = o.string("id")!!,
            formatId = o.string("format_id")!!,
            fixtureClass = o.string("class")!!,
            raw = RawMessage(
                id = o.string("id")!!,
                sourceType = if (o.string("channel") == "sms") SourceType.SMS else SourceType.NOTIFICATION,
                sender = o.string("sender")!!,
                body = o.string("text")!!,
                receivedAt = Instant.parse(o.string("received_at")!!),
            ),
            ledgerIds = o.getValue("ledger_ids").jsonArray.map { it.jsonPrimitive.content },
            truth = Truth(
                isTxn = truth.getValue("is_txn").jsonPrimitive.boolean,
                kind = truth.string("kind")?.let(TxnKind::valueOf),
                amount = truth.long("amount")?.let { Money(it, currencyOf(truth)) },
                direction = truth.string("direction")?.let(Direction::valueOf),
                accountLast4 = truth.string("account_last4"),
                merchant = truth.string("merchant"),
                refNo = truth.string("ref_no"),
                balance = truth.long("balance")?.let(::inr),
                date = truth.string("date")?.let(LocalDate::parse),
            ),
        )
    }

    private fun JsonObject.array(key: String): List<JsonObject> = getValue(key).jsonArray.map { it.jsonObject }

    private fun JsonObject.string(key: String): String? =
        get(key)?.takeUnless { it is JsonNull }?.jsonPrimitive?.content

    private fun JsonObject.long(key: String): Long? = get(key)?.takeUnless { it is JsonNull }?.jsonPrimitive?.long
}
