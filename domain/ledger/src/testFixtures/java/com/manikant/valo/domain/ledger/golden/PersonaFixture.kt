package com.manikant.valo.domain.ledger.golden

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.domain.ledger.CapturedTransaction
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

/** One persona of the synthetic generator (`evals/fixtures/<persona>/`): its ground-truth ledger and its inbox. */
class PersonaFixture(
    val persona: String,
    val instruments: List<TruthInstrument>,
    val transactions: List<TruthTransaction>,
    val cycles: List<TruthCycle>,
    val messages: List<FixtureMessage>,
) {
    data class TruthInstrument(
        val id: String,
        val type: InstrumentType,
        val last4: String?,
        val fundedBy: String?,
        /** "Kestrel Bank", "LaterLane"; `null` for cash. */
        val issuerName: String?,
        /** At the start of the fixture; owed for cards and BNPL. `null` for cards that hold no money. */
        val openingBalance: Money?,
    )

    data class TruthLink(val type: String, val to: String)

    data class TruthTransaction(
        val id: String,
        val at: Instant,
        val instrumentId: String,
        /** The card a debit-card payment went through; [instrumentId] is the account it debited. */
        val via: String?,
        val kind: TxnKind,
        val direction: Direction,
        val amount: Money,
        val merchantKey: String?,
        /** The merchant or payee's display name. */
        val merchant: String?,
        val vpa: String?,
        val category: String?,
        val links: List<TruthLink>,
    )

    data class TruthCycle(
        val id: String,
        val instrumentId: String,
        val statementDate: LocalDate,
        val dueDate: LocalDate,
        val totalDue: Money,
        val minDue: Money,
        val paid: Money,
    )

    data class FixtureMessage(
        val id: String,
        val receivedAt: Instant,
        val sourceType: SourceType,
        val sender: String,
        val messageClass: String,
        val text: String,
        val ledgerIds: List<String>,
        val relatedIds: List<String>,
        val truth: JsonObject,
    ) {
        val isTransaction: Boolean get() = truth.getValue("is_txn").jsonPrimitive.boolean

        fun raw() = RawMessage(id = id, sourceType = sourceType, sender = sender, body = text, receivedAt = receivedAt)

        /**
         * The message as a perfect extractor would read it; [kindOf] can hide what only structure
         * should decide. The amount is in rupees unless the truth names a `currency`: a card spend
         * abroad prints what was spent ("EUR 42.50"), and the ledger converts it.
         */
        fun captured(kindOf: (TxnKind, Direction) -> TxnKind = { kind, _ -> kind }): CapturedTransaction {
            val direction = Direction.valueOf(truth.string("direction")!!)
            val currency = truth.string("currency")?.let(Currency::of) ?: CURRENCY
            val extraction = ExtractedTransaction(
                rawMessageId = id,
                kind = kindOf(TxnKind.valueOf(truth.string("kind")!!), direction),
                amount = Money(truth.getValue("amount").jsonPrimitive.long, currency),
                direction = direction,
                accountLast4 = truth.string("account_last4"),
                merchant = truth.string("merchant"),
                refNo = truth.string("ref_no"),
                balance = truth.long("balance")?.let(::inr),
                date = truth.string("date")?.let(LocalDate::parse),
                parsedBy = ParsedBy.TEMPLATE,
                confidence = 1f,
            )
            return CapturedTransaction(raw(), extraction)
        }
    }

    companion object {
        val PERSONAS = listOf("salaried", "freelancer", "student", "family")

        /**
         * Generator v1 also has the traveller, who spends euros and dollars on a rupee card. Not
         * in [PERSONAS] (the golden tests): its truth amounts are the rupee bills, while the ledger
         * holds what each alert says was spent, in its currency, and converts it with [rates].
         */
        val V1_PERSONAS = PERSONAS + "traveller" + "investor"

        /**
         * The personas the v1 golden tests run: [PERSONAS] and the investor (#294), who moves money to
         * their own account at a bank Valo doesn't read and into funds, all in rupees. Generator v1 only.
         */
        val V1_GOLDEN = PERSONAS + "investor"

        private val json = Json { ignoreUnknownKeys = true }

        /** The generator's personas are Indian: every amount, and the home currency, is in rupees. */
        val CURRENCY: Currency = Currency.INR

        fun inr(paise: Long) = Money(paise, CURRENCY)

        /**
         * The fixtures of generator [version]: `evals/fixtures` for v0 (`null`), `evals/fixtures/<version>`
         * for later ones (v1 adds statements and totals but keeps the ledger and message schema). The
         * root comes from the Gradle-provided `valo.fixtures` property, or by walking up from the
         * working directory.
         */
        fun fixturesDir(version: String? = null): File {
            val root = System.getProperty("valo.fixtures")?.let(::File)
                ?: generateSequence(File("").absoluteFile) { it.parentFile }
                    .map { File(it, "evals/fixtures") }
                    .first { it.isDirectory }
            return if (version == null) root else File(root, version)
        }

        fun load(persona: String, root: File = fixturesDir()): PersonaFixture {
            val dir = File(root, persona)
            val ledger = json.parseToJsonElement(File(dir, "ledger.json").readText()).jsonObject
            val messages = File(dir, "messages.jsonl").readLines().filter { it.isNotBlank() }
                .map { message(json.parseToJsonElement(it).jsonObject) }
            return PersonaFixture(
                persona = persona,
                instruments = ledger.array("instruments").map(::instrument),
                transactions = ledger.array("transactions").map(::transaction),
                cycles = ledger.array("cycles").map(::cycle),
                messages = messages,
            )
        }

        /**
         * The persona's exchange rates (`fx_rates` in its ledger: currency → day → rupees per unit,
         * as published decimals), for an `FxRateTable`; empty for a persona that spends only rupees.
         */
        fun rates(persona: String, root: File = fixturesDir()): List<FxRate> {
            val ledger = json.parseToJsonElement(File(File(root, persona), "ledger.json").readText()).jsonObject
            val byCurrency = ledger["fx_rates"]?.jsonObject ?: return emptyList()
            return byCurrency.flatMap { (code, days) ->
                days.jsonObject.map { (day, rate) ->
                    FxRate.parse(Currency.of(code), CURRENCY, LocalDate.parse(day), rate.jsonPrimitive.content)
                }
            }
        }

        private fun instrument(o: JsonObject) = TruthInstrument(
            id = o.string("id")!!,
            type = InstrumentType.valueOf(o.string("type")!!),
            last4 = o.string("last4"),
            fundedBy = o.string("funded_by"),
            issuerName = o.string("issuer_name"),
            openingBalance = o.long("opening_balance_paise")?.let(::inr),
        )

        private fun transaction(o: JsonObject) = TruthTransaction(
            id = o.string("id")!!,
            at = Instant.parse(o.string("at")!!),
            instrumentId = o.string("instrument_id")!!,
            via = o.string("via_instrument_id"),
            kind = TxnKind.valueOf(o.string("kind")!!),
            direction = Direction.valueOf(o.string("direction")!!),
            amount = inr(o.long("amount_paise")!!),
            merchantKey = o.string("merchant_key"),
            merchant = o.string("merchant"),
            vpa = o.string("vpa"),
            category = o.string("category"),
            links = o.array("links").map { TruthLink(it.string("type")!!, it.string("to")!!) },
        )

        private fun cycle(o: JsonObject) = TruthCycle(
            id = o.string("id")!!,
            instrumentId = o.string("instrument_id")!!,
            statementDate = LocalDate.parse(o.string("statement_date")!!),
            dueDate = LocalDate.parse(o.string("due_date")!!),
            totalDue = inr(o.long("total_due_paise")!!),
            minDue = inr(o.long("min_due_paise")!!),
            paid = inr(o.long("paid_paise")!!),
        )

        private fun message(o: JsonObject) = FixtureMessage(
            id = o.string("id")!!,
            receivedAt = Instant.parse(o.string("received_at")!!),
            sourceType = if (o.string("channel") == "sms") SourceType.SMS else SourceType.NOTIFICATION,
            sender = o.string("sender")!!,
            messageClass = o.string("class")!!,
            text = o.string("text")!!,
            ledgerIds = o.strings("ledger_ids"),
            relatedIds = o.strings("related_ids"),
            truth = o.getValue("truth").jsonObject,
        )

        private fun JsonObject.array(key: String): List<JsonObject> = getValue(key).jsonArray.map { it.jsonObject }

        private fun JsonObject.strings(key: String): List<String> = getValue(key).jsonArray.map {
            it.jsonPrimitive.content
        }

        private fun JsonObject.string(key: String): String? = get(key)?.takeUnless {
            it is JsonNull
        }?.jsonPrimitive?.content

        private fun JsonObject.long(key: String): Long? = get(key)?.takeUnless { it is JsonNull }?.jsonPrimitive?.long
    }
}
